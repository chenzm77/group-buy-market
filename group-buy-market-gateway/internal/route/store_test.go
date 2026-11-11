package route

import (
	"sync"
	"testing"
)

func contracts(manifests ...Manifest) (Catalog, map[string]Manifest) {
	catalog := Catalog{SchemaVersion: 2, DataIDs: []string{}}
	incoming := make(map[string]Manifest)
	for _, manifest := range manifests {
		dataID := manifestDataID(manifest.ServiceName, manifest.ServiceVersion)
		catalog.DataIDs = append(catalog.DataIDs, dataID)
		incoming[dataID] = manifest
	}
	return catalog, incoming
}

func TestVersionsCoexistSwitchAndRollbackWithIndependentContracts(t *testing.T) {
	store := NewStore()
	v1, v2 := authManifest(t, "1.0.0"), authManifest(t, "2.0.0")
	v1.Routes = append(v1.Routes, v1.Routes[0])
	v1.Routes[1].Path = "/api/auth/old-only"
	v2.Routes[0].Access = Login
	v2.Routes[0].MethodName = "loginV2"
	v2.Routes[0].ParameterTypes = []string{"example.NewRequest"}
	v2.Routes = append(v2.Routes, v2.Routes[0])
	v2.Routes[1].Path = "/api/auth/new-only"
	catalog, incoming := contracts(v1, v2)
	for _, version := range []string{"1.0.0", "2.0.0", "1.0.0"} {
		if err := store.replace(catalog, incoming, defaultTraffic(version)); err != nil {
			t.Fatal(err)
		}
		entry, found := lookup(store, "POST", "/api/auth/login")
		if !found || entry.ServiceVersion != version || entry.Route.DubboVersion != version {
			t.Fatalf("wrong selected version: %+v", entry)
		}
		_, oldOnly := lookup(store, "POST", "/api/auth/old-only")
		_, newOnly := lookup(store, "POST", "/api/auth/new-only")
		if oldOnly != (version == "1.0.0") || newOnly != (version == "2.0.0") {
			t.Fatal("endpoint leaked across versions")
		}
		if version == "2.0.0" && (entry.Route.Access != Login || entry.Route.MethodName != "loginV2" || entry.Route.ParameterTypes[0] != "example.NewRequest") {
			t.Fatal("selected version reused another contract", entry)
		}
		if versions, routes := store.Summary(); versions != 2 || routes != 2 {
			t.Fatalf("versions=%d routes=%d", versions, routes)
		}
	}
	if _, found := lookup(store, "GET", "/api/auth/login"); found {
		t.Fatal("method ignored")
	}
}

func TestRegistrationDoesNotActivateTrafficAndEmptyVersionIsValid(t *testing.T) {
	store := NewStore()
	v1 := authManifest(t, "1.0.0")
	catalog, incoming := contracts(v1)
	if err := store.replace(catalog, incoming, noTraffic()); err != nil {
		t.Fatal(err)
	}
	if _, found := lookup(store, "POST", "/api/auth/login"); found {
		t.Fatal("registered service automatically enabled")
	}
	v2 := authManifest(t, "2.0.0")
	v2.Routes = []Route{}
	catalog, incoming = contracts(v1, v2)
	if err := store.replace(catalog, incoming, defaultTraffic("2.0.0")); err != nil {
		t.Fatal(err)
	}
	if _, found := lookup(store, "POST", "/api/auth/login"); found {
		t.Fatal("empty version fell back to old version")
	}
	if versions, routes := store.Summary(); versions != 2 || routes != 0 {
		t.Fatalf("versions=%d routes=%d", versions, routes)
	}
}

func TestRejectedUpdatesPreserveSnapshotAndRemovalRequiresTrafficChange(t *testing.T) {
	store := NewStore()
	v1, v2 := authManifest(t, "1.0.0"), authManifest(t, "2.0.0")
	catalog, incoming := contracts(v1, v2)
	traffic := defaultTraffic("1.0.0")
	if err := store.replace(catalog, incoming, traffic); err != nil {
		t.Fatal(err)
	}
	mutated := authManifest(t, "1.0.0")
	mutated.Routes[0].Access = Admin
	badCatalog, badIncoming := contracts(mutated, v2)
	if err := store.replace(badCatalog, badIncoming, traffic); err == nil {
		t.Fatal("same-version mutation accepted")
	}
	if err := store.replace(catalog, incoming, defaultTraffic("9.0.0")); err == nil {
		t.Fatal("unpublished default accepted")
	}
	if err := store.replace(catalog, map[string]Manifest{}, traffic); err == nil {
		t.Fatal("missing contract accepted")
	}
	remaining, remainingIncoming := contracts(v2)
	if err := store.replace(remaining, remainingIncoming, traffic); err == nil {
		t.Fatal("active version removed")
	}
	entry, _ := lookup(store, "POST", "/api/auth/login")
	if entry.ServiceVersion != "1.0.0" || entry.Route.Access != Public {
		t.Fatal("failed update changed live routing", entry)
	}
	if err := store.replace(remaining, remainingIncoming, defaultTraffic("2.0.0")); err != nil {
		t.Fatal(err)
	}
	entry, _ = lookup(store, "POST", "/api/auth/login")
	if entry.ServiceVersion != "2.0.0" {
		t.Fatal("switch/removal not applied together")
	}
	empty, none := contracts()
	if err := store.replace(empty, none, noTraffic()); err != nil {
		t.Fatal(err)
	}
	if _, found := lookup(store, "POST", "/api/auth/login"); found {
		t.Fatal("removed service remains exposed")
	}
}

func TestCrossServicePathConflictIncludesInactiveVersions(t *testing.T) {
	store := NewStore()
	auth, user := authManifest(t, "1.0.0"), authManifest(t, "2.0.0")
	user.ServiceName = "group-buy-market-user"
	catalog, incoming := contracts(auth)
	if err := store.replace(catalog, incoming, defaultTraffic("1.0.0")); err != nil {
		t.Fatal(err)
	}
	catalog, incoming = contracts(auth, user)
	if err := store.replace(catalog, incoming, defaultTraffic("1.0.0")); err == nil {
		t.Fatal("ambiguous path owner accepted")
	}
	if versions, routes := store.Summary(); versions != 1 || routes != 1 {
		t.Fatal("rejected update changed snapshot")
	}
	// 不同 HTTP 方法可以有不同归属。
	user.Routes[0].HTTPMethod = "GET"
	catalog, incoming = contracts(auth, user)
	if err := store.replace(catalog, incoming, defaultTraffic("1.0.0")); err != nil {
		t.Fatal(err)
	}
}

func TestSnapshotDoesNotShareMutableInputOrOutput(t *testing.T) {
	store := NewStore()
	manifest := authManifest(t, "1.0.0")
	catalog, incoming := contracts(manifest)
	traffic := defaultTraffic("1.0.0")
	if err := store.replace(catalog, incoming, traffic); err != nil {
		t.Fatal(err)
	}
	manifest.Routes[0].ParameterTypes[0] = "mutated.input"
	traffic.Services[manifest.ServiceName] = ServiceTraffic{DefaultVersion: "9.0.0"}
	entry, _ := lookup(store, "POST", "/api/auth/login")
	entry.Route.ParameterTypes[0] = "mutated.output"
	entry, _ = lookup(store, "POST", "/api/auth/login")
	if entry.Route.ParameterTypes[0] != "com.github.chenzm77.auth.api.dto.PhoneCodeAuthRequestDTO" || entry.ServiceVersion != "1.0.0" {
		t.Fatal("caller mutated snapshot", entry)
	}
}

func TestConcurrentLookupsUseOneVersionSnapshot(t *testing.T) {
	store := NewStore()
	v1, v2 := authManifest(t, "1.0.0"), authManifest(t, "2.0.0")
	v1.Routes[0].MethodName, v1.Routes[0].ParameterTypes = "1.0.0", []string{"1.0.0"}
	v2.Routes[0].MethodName, v2.Routes[0].ParameterTypes = "2.0.0", []string{"2.0.0"}
	v2.Routes[0].Access = Admin
	catalog, incoming := contracts(v1, v2)
	if err := store.replace(catalog, incoming, defaultTraffic("1.0.0")); err != nil {
		t.Fatal(err)
	}
	var readers sync.WaitGroup
	for range 8 {
		readers.Go(func() {
			for range 5000 {
				entry, found := lookup(store, "POST", "/api/auth/login")
				if !found || entry.ServiceVersion != entry.Route.DubboVersion || entry.ServiceVersion != entry.Route.MethodName || entry.ServiceVersion != entry.Route.ParameterTypes[0] || (entry.Route.Access == Admin) != (entry.ServiceVersion == "2.0.0") {
					t.Error("reader observed mixed contracts", entry)
					return
				}
			}
		})
	}
	for index := range 200 {
		version := "1.0.0"
		if index%2 == 0 {
			version = "2.0.0"
		}
		if err := store.replace(catalog, incoming, defaultTraffic(version)); err != nil {
			t.Fatal(err)
		}
	}
	readers.Wait()
}

func lookup(store *Store, method, path string) (Entry, bool) {
	matched, found := store.Match(method, path)
	if !found {
		return Entry{}, false
	}
	return matched.Select(0)
}

func TestCanaryReferencesAndPinnedMatch(t *testing.T) {
	store := NewStore()
	v1, v2 := authManifest(t, "1.0.0"), authManifest(t, "2.0.0")
	v2.Routes[0].Access = Admin
	v2.Routes[0].ParameterTypes = []string{"example.NewRequest"}
	catalog, incoming := contracts(v1, v2)
	traffic := canaryTraffic("2.0.0", 0, "1")
	if err := store.replace(catalog, incoming, traffic); err != nil {
		t.Fatal(err)
	}
	pinned, _ := store.Match("POST", "/api/auth/login")
	if !pinned.NeedsIdentity() {
		t.Fatal("allowlist must identify user at zero percent")
	}
	// 配置调用方、返回结果都不能修改快照。
	traffic.Services[v1.ServiceName].Canary.UserIDs[0] = "2"
	traffic.Services[v1.ServiceName].Canary.Version = "9.0.0"
	entry, found := pinned.Select(1)
	if !found || entry.ServiceVersion != "2.0.0" || entry.Route.Access != Admin {
		t.Fatal("rule mutated", entry)
	}
	entry.Route.ParameterTypes[0] = "mutated"
	entry, _ = pinned.Select(1)
	if entry.Route.ParameterTypes[0] != "example.NewRequest" {
		t.Fatal("result mutated snapshot")
	}
	if err := store.replace(catalog, incoming, canaryTraffic("9.0.0", 5)); err == nil {
		t.Fatal("unregistered canary accepted")
	}
	removed, onlyV1 := contracts(v1)
	if err := store.replace(removed, onlyV1, canaryTraffic("2.0.0", 0, "1")); err == nil {
		t.Fatal("referenced canary removed")
	}
	if err := store.replace(removed, onlyV1, defaultTraffic("1.0.0")); err != nil {
		t.Fatal(err)
	}
	// 已匹配请求即使跨过配置更新，也持有自己的规则和契约。
	entry, _ = pinned.Select(1)
	if entry.ServiceVersion != "2.0.0" {
		t.Fatal("inflight selection changed with traffic")
	}
	newMatch, _ := store.Match("POST", "/api/auth/login")
	entry, _ = newMatch.Select(1)
	if entry.ServiceVersion != "1.0.0" || newMatch.NeedsIdentity() {
		t.Fatal("canary withdrawal not effective")
	}
}

func TestCanaryMissingEndpointDoesNotFallback(t *testing.T) {
	store := NewStore()
	v1, v2 := authManifest(t, "1.0.0"), authManifest(t, "2.0.0")
	v2.Routes[0].Path = "/api/auth/new-only"
	catalog, incoming := contracts(v1, v2)
	if err := store.replace(catalog, incoming, canaryTraffic("2.0.0", 100)); err != nil {
		t.Fatal(err)
	}
	for _, tc := range []struct {
		path  string
		user  int64
		found bool
	}{
		{"/api/auth/login", 0, true}, {"/api/auth/login", 1, false},
		{"/api/auth/new-only", 0, false}, {"/api/auth/new-only", 1, true},
	} {
		matched, found := store.Match("POST", tc.path)
		if !found {
			t.Fatal("owner not found")
		}
		_, found = matched.Select(tc.user)
		if found != tc.found {
			t.Fatal("version fallback", tc)
		}
	}
}

func TestConcurrentCanaryChangesKeepRuleAndContractTogether(t *testing.T) {
	store := NewStore()
	v1, v2, v3 := authManifest(t, "1.0.0"), authManifest(t, "2.0.0"), authManifest(t, "3.0.0")
	v2.Routes[0].MethodName = "second"
	v3.Routes[0].MethodName = "third"
	catalog, incoming := contracts(v1, v2, v3)
	if err := store.replace(catalog, incoming, canaryTraffic("2.0.0", 0, "1")); err != nil {
		t.Fatal(err)
	}
	var readers sync.WaitGroup
	for range 4 {
		readers.Go(func() {
			for range 3000 {
				matched, found := store.Match("POST", "/api/auth/login")
				if !found {
					t.Error("lost route")
					return
				}
				a, _ := matched.Select(1)
				b, _ := matched.Select(2)
				if !((a.ServiceVersion == "2.0.0" && a.Route.MethodName == "second" && b.ServiceVersion == "1.0.0") ||
					(a.ServiceVersion == "1.0.0" && b.ServiceVersion == "3.0.0" && b.Route.MethodName == "third")) {
					t.Error("mixed selection snapshot", a, b)
					return
				}
			}
		})
	}
	for index := range 100 {
		traffic := canaryTraffic("2.0.0", 0, "1")
		if index%2 == 0 {
			traffic = canaryTraffic("3.0.0", 0, "2")
		}
		if err := store.replace(catalog, incoming, traffic); err != nil {
			t.Fatal(err)
		}
	}
	readers.Wait()
}
