package route

import (
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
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
	router := NewRouter()
	v1, v2 := authManifest(t, "1.0.0"), authManifest(t, "2.0.0")
	v1.Routes = append(v1.Routes, v1.Routes[0])
	v1.Routes[1].Path = "/api/auth/old-only"
	v2.Routes[0].Access = Login
	v2.Routes[0].Backend.Dubbo.InterfaceName = "com.github.chenzm77.auth.api.v2_0_0.IAuthService"
	v2.Routes[0].Backend.Dubbo.MethodName = "loginV2"
	v2.Routes[0].Backend.Dubbo.ParameterTypes = []string{"com.github.chenzm77.auth.api.v2_0_0.dto.PhoneCodeAuthRequestDTO"}
	v2.Routes = append(v2.Routes, v2.Routes[0])
	v2.Routes[1].Path = "/api/auth/new-only"
	catalog, incoming := contracts(v1, v2)
	for _, version := range []string{"1.0.0", "2.0.0", "1.0.0"} {
		if err := router.replace(catalog, incoming, defaultTraffic(version)); err != nil {
			t.Fatal(err)
		}
		resolvedRoute, found := lookup(router, "POST", "/api/auth/login")
		if !found || resolvedRoute.ServiceVersion != version || resolvedRoute.Route.Backend.Dubbo.DubboVersion != version {
			t.Fatalf("wrong selected version: %+v", resolvedRoute)
		}
		_, oldOnly := lookup(router, "POST", "/api/auth/old-only")
		_, newOnly := lookup(router, "POST", "/api/auth/new-only")
		if oldOnly != (version == "1.0.0") || newOnly != (version == "2.0.0") {
			t.Fatal("endpoint leaked across versions")
		}
		want := v1.Routes[0]
		if version == "2.0.0" {
			want = v2.Routes[0]
		}
		gotRPC, wantRPC := resolvedRoute.Route.Backend.Dubbo, want.Backend.Dubbo
		if resolvedRoute.Route.Access != want.Access || gotRPC.InterfaceName != wantRPC.InterfaceName ||
			gotRPC.MethodName != wantRPC.MethodName || gotRPC.ParameterTypes[0] != wantRPC.ParameterTypes[0] {
			t.Fatal("selected version reused another contract", resolvedRoute)
		}
		if versions, routes := router.Summary(); versions != 2 || routes != 2 {
			t.Fatalf("versions=%d routes=%d", versions, routes)
		}
	}
	if _, found := lookup(router, "GET", "/api/auth/login"); found {
		t.Fatal("method ignored")
	}
}

func TestRegistrationDoesNotActivateTrafficAndEmptyVersionIsValid(t *testing.T) {
	router := NewRouter()
	v1 := authManifest(t, "1.0.0")
	catalog, incoming := contracts(v1)
	if err := router.replace(catalog, incoming, noTraffic()); err != nil {
		t.Fatal(err)
	}
	if _, found := lookup(router, "POST", "/api/auth/login"); found {
		t.Fatal("registered service automatically enabled")
	}
	v2 := authManifest(t, "2.0.0")
	v2.Routes = []Route{}
	catalog, incoming = contracts(v1, v2)
	if err := router.replace(catalog, incoming, defaultTraffic("2.0.0")); err != nil {
		t.Fatal(err)
	}
	if _, found := lookup(router, "POST", "/api/auth/login"); found {
		t.Fatal("empty version fell back to old version")
	}
	if versions, routes := router.Summary(); versions != 2 || routes != 0 {
		t.Fatalf("versions=%d routes=%d", versions, routes)
	}
}

func TestRejectedUpdatesPreserveSnapshotAndRemovalRequiresTrafficChange(t *testing.T) {
	router := NewRouter()
	v1, v2 := authManifest(t, "1.0.0"), authManifest(t, "2.0.0")
	catalog, incoming := contracts(v1, v2)
	traffic := defaultTraffic("1.0.0")
	if err := router.replace(catalog, incoming, traffic); err != nil {
		t.Fatal(err)
	}
	mutated := authManifest(t, "1.0.0")
	mutated.Routes[0].Access = Admin
	badCatalog, badIncoming := contracts(mutated, v2)
	if err := router.replace(badCatalog, badIncoming, traffic); err == nil {
		t.Fatal("same-version mutation accepted")
	}
	if err := router.replace(catalog, incoming, defaultTraffic("9.0.0")); err == nil {
		t.Fatal("unpublished default accepted")
	}
	if err := router.replace(catalog, map[string]Manifest{}, traffic); err == nil {
		t.Fatal("missing contract accepted")
	}
	remaining, remainingIncoming := contracts(v2)
	if err := router.replace(remaining, remainingIncoming, traffic); err == nil {
		t.Fatal("active version removed")
	}
	resolvedRoute, _ := lookup(router, "POST", "/api/auth/login")
	if resolvedRoute.ServiceVersion != "1.0.0" || resolvedRoute.Route.Access != Public {
		t.Fatal("failed update changed live routing", resolvedRoute)
	}
	if err := router.replace(remaining, remainingIncoming, defaultTraffic("2.0.0")); err != nil {
		t.Fatal(err)
	}
	resolvedRoute, _ = lookup(router, "POST", "/api/auth/login")
	if resolvedRoute.ServiceVersion != "2.0.0" {
		t.Fatal("switch/removal not applied together")
	}
	empty, none := contracts()
	if err := router.replace(empty, none, noTraffic()); err != nil {
		t.Fatal(err)
	}
	if _, found := lookup(router, "POST", "/api/auth/login"); found {
		t.Fatal("removed service remains exposed")
	}
}

func TestCrossServiceOverridesResolveOnlyActiveConflicts(t *testing.T) {
	router := NewRouter()
	auth, user := authManifest(t, "1.0.0"), authManifest(t, "2.0.0")
	user.ServiceName = "group-buy-market-user"
	userV1 := cloneManifest(user)
	userV1.ServiceVersion = "1.0.0"
	userV1.Routes[0].HTTPMethod = "GET"
	catalog, incoming := contracts(auth, userV1, user)
	traffic := defaultTraffic("1.0.0")
	traffic.Services[user.ServiceName] = ServiceTrafficPolicy{DefaultVersion: "1.0.0"}
	if err := router.replace(catalog, incoming, traffic); err != nil {
		t.Fatal("inactive overlapping manifest should be loadable", err)
	}
	key := Key{Method: "POST", Path: auth.Routes[0].Path}
	pinned, _ := router.Match(key.Method, key.Path)
	traffic.Services[user.ServiceName] = ServiceTrafficPolicy{DefaultVersion: "1.0.0", Canary: &CanaryRule{Version: "2.0.0"}}
	if err := router.replace(catalog, incoming, traffic); err == nil {
		t.Fatal("overlapping enabled services accepted without an entry rule")
	}
	if resolved, ok := lookup(router, key.Method, key.Path); !ok || resolved.ServiceName != auth.ServiceName {
		t.Fatal("invalid update changed live target", resolved)
	}
	authTarget := TrafficTarget{auth.ServiceName, auth.ServiceVersion}
	userTarget := TrafficTarget{user.ServiceName, user.ServiceVersion}
	override := RouteOverride{HTTPMethod: key.Method, Path: key.Path, DefaultTarget: userTarget,
		Canary: &RouteCanary{Target: authTarget, UserIDs: []string{"42"}}}
	traffic.RouteOverrides = []RouteOverride{override}
	if err := router.replace(catalog, incoming, traffic); err != nil {
		t.Fatal(err)
	}
	selector, _ := router.Match(key.Method, key.Path)
	override.Canary.UserIDs[0] = "43"
	for id, want := range map[int64]TrafficTarget{0: userTarget, 42: authTarget, 43: userTarget} {
		resolved, ok := selector.Select(id)
		if !ok || resolved.ServiceName != want.ServiceName || resolved.ServiceVersion != want.ServiceVersion {
			t.Fatal("explicit target was re-selected by a service policy", id, resolved)
		}
	}
	if old, ok := pinned.Select(43); !ok || old.ServiceName != auth.ServiceName {
		t.Fatal("in-flight match changed target", old)
	}
	if other, ok := lookup(router, "GET", key.Path); !ok || other.ServiceVersion != userV1.ServiceVersion || other.ServiceName != user.ServiceName {
		t.Fatal("override affected another method", other)
	}
	if versions, routes := router.Summary(); versions != 3 || routes != 2 {
		t.Fatalf("versions=%d routes=%d", versions, routes)
	}
	for _, invalid := range []RouteOverride{
		{HTTPMethod: key.Method, Path: key.Path, DefaultTarget: TrafficTarget{"missing", "1.0.0"}},
		{HTTPMethod: key.Method, Path: key.Path, DefaultTarget: TrafficTarget{user.ServiceName, "1.0.0"}},
		{HTTPMethod: key.Method, Path: key.Path, DefaultTarget: userTarget, Canary: &RouteCanary{Target: TrafficTarget{user.ServiceName, "1.0.0"}}},
		{HTTPMethod: key.Method, Path: key.Path, DefaultTarget: userTarget, Canary: &RouteCanary{Target: TrafficTarget{user.ServiceName, "9.0.0"}}},
	} {
		traffic.RouteOverrides = []RouteOverride{invalid}
		if err := router.replace(catalog, incoming, traffic); err == nil {
			t.Fatal("override with absent target or route accepted", invalid)
		}
		if live, ok := lookup(router, key.Method, key.Path); !ok || live.ServiceName != user.ServiceName {
			t.Fatal("invalid override displaced live entry", live)
		}
	}
}

func TestEntryPercentageUsesPathBucketAcrossTargetChanges(t *testing.T) {
	router := NewRouter()
	base, next, moved := authManifest(t, "1.0.0"), authManifest(t, "1.1.0"), authManifest(t, "2.0.0")
	moved.ServiceName = "replacement"
	catalog, incoming := contracts(base, next, moved)
	for _, candidate := range []Manifest{next, moved} {
		traffic := Traffic{SchemaVersion: 2, Services: map[string]ServiceTrafficPolicy{}, RouteOverrides: []RouteOverride{{
			HTTPMethod: "POST", Path: "/api/auth/login", DefaultTarget: TrafficTarget{base.ServiceName, base.ServiceVersion},
			Canary: &RouteCanary{Target: TrafficTarget{candidate.ServiceName, candidate.ServiceVersion}, Percentage: 40},
		}}}
		if err := router.replace(catalog, incoming, traffic); err != nil {
			t.Fatal(err)
		}
		selector, ok := router.Match("POST", "/api/auth/login")
		if !ok || !selector.NeedsIdentity() {
			t.Fatal("explicit entry should work without a service policy")
		}
		// 此入口的用户 1、42 的桶号为 3625、5248，与目标服务和版本无关。
		for userID, want := range map[int64]Manifest{0: base, 1: candidate, 42: base} {
			resolved, ok := selector.Select(userID)
			if !ok || resolved.ServiceName != want.ServiceName || resolved.ServiceVersion != want.ServiceVersion {
				t.Fatalf("user %d: got %s@%s, want %s@%s", userID, resolved.ServiceName, resolved.ServiceVersion, want.ServiceName, want.ServiceVersion)
			}
		}
	}
}

func TestSnapshotDoesNotShareMutableInputOrOutput(t *testing.T) {
	router := NewRouter()
	manifest := authManifest(t, "1.0.0")
	catalog, incoming := contracts(manifest)
	traffic := defaultTraffic("1.0.0")
	if err := router.replace(catalog, incoming, traffic); err != nil {
		t.Fatal(err)
	}
	manifest.Routes[0].Backend.Dubbo.ParameterTypes[0] = "mutated.input"
	traffic.Services[manifest.ServiceName] = ServiceTrafficPolicy{DefaultVersion: "9.0.0"}
	resolvedRoute, _ := lookup(router, "POST", "/api/auth/login")
	resolvedRoute.Route.Backend.Dubbo.ParameterTypes[0] = "mutated.output"
	resolvedRoute, _ = lookup(router, "POST", "/api/auth/login")
	if resolvedRoute.Route.Backend.Dubbo.ParameterTypes[0] != "com.github.chenzm77.auth.api.dto.PhoneCodeAuthRequestDTO" || resolvedRoute.ServiceVersion != "1.0.0" {
		t.Fatal("caller mutated snapshot", resolvedRoute)
	}
}

func TestConcurrentLookupsUseOneVersionSnapshot(t *testing.T) {
	router := NewRouter()
	v1, v2 := authManifest(t, "1.0.0"), authManifest(t, "2.0.0")
	v1.Routes[0].Backend.Dubbo.MethodName, v1.Routes[0].Backend.Dubbo.ParameterTypes = "1.0.0", []string{"1.0.0"}
	v2.Routes[0].Backend.Dubbo.MethodName, v2.Routes[0].Backend.Dubbo.ParameterTypes = "2.0.0", []string{"2.0.0"}
	v2.Routes[0].Access = Admin
	catalog, incoming := contracts(v1, v2)
	if err := router.replace(catalog, incoming, defaultTraffic("1.0.0")); err != nil {
		t.Fatal(err)
	}
	var readers sync.WaitGroup
	for range 8 {
		readers.Go(func() {
			for range 5000 {
				resolvedRoute, found := lookup(router, "POST", "/api/auth/login")
				if !found || resolvedRoute.ServiceVersion != resolvedRoute.Route.Backend.Dubbo.DubboVersion || resolvedRoute.ServiceVersion != resolvedRoute.Route.Backend.Dubbo.MethodName || resolvedRoute.ServiceVersion != resolvedRoute.Route.Backend.Dubbo.ParameterTypes[0] || (resolvedRoute.Route.Access == Admin) != (resolvedRoute.ServiceVersion == "2.0.0") {
					t.Error("reader observed mixed contracts", resolvedRoute)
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
		if err := router.replace(catalog, incoming, defaultTraffic(version)); err != nil {
			t.Fatal(err)
		}
	}
	readers.Wait()
}

func lookup(router *Router, method, path string) (ResolvedRoute, bool) {
	selector, found := router.Match(method, path)
	if !found {
		return ResolvedRoute{}, false
	}
	return selector.Select(0)
}

func TestCanaryReferencesAndPinnedMatch(t *testing.T) {
	router := NewRouter()
	v1, v2 := authManifest(t, "1.0.0"), authManifest(t, "2.0.0")
	v2.Routes[0].Access = Admin
	v2.Routes[0].Backend.Dubbo.ParameterTypes = []string{"example.NewRequest"}
	catalog, incoming := contracts(v1, v2)
	traffic := canaryTraffic("2.0.0", 0, "1")
	if err := router.replace(catalog, incoming, traffic); err != nil {
		t.Fatal(err)
	}
	pinned, _ := router.Match("POST", "/api/auth/login")
	if !pinned.NeedsIdentity() {
		t.Fatal("allowlist must identify user at zero percent")
	}
	// 配置调用方、返回结果都不能修改快照。
	traffic.Services[v1.ServiceName].Canary.UserIDs[0] = "2"
	traffic.Services[v1.ServiceName].Canary.Version = "9.0.0"
	resolvedRoute, found := pinned.Select(1)
	if !found || resolvedRoute.ServiceVersion != "2.0.0" || resolvedRoute.Route.Access != Admin {
		t.Fatal("rule mutated", resolvedRoute)
	}
	resolvedRoute.Route.Backend.Dubbo.ParameterTypes[0] = "mutated"
	resolvedRoute, _ = pinned.Select(1)
	if resolvedRoute.Route.Backend.Dubbo.ParameterTypes[0] != "example.NewRequest" {
		t.Fatal("result mutated snapshot")
	}
	if err := router.replace(catalog, incoming, canaryTraffic("9.0.0", 5)); err == nil {
		t.Fatal("unregistered canary accepted")
	}
	removed, onlyV1 := contracts(v1)
	if err := router.replace(removed, onlyV1, canaryTraffic("2.0.0", 0, "1")); err == nil {
		t.Fatal("referenced canary removed")
	}
	if err := router.replace(removed, onlyV1, defaultTraffic("1.0.0")); err != nil {
		t.Fatal(err)
	}
	// 已匹配请求即使跨过配置更新，也持有自己的规则和契约。
	resolvedRoute, _ = pinned.Select(1)
	if resolvedRoute.ServiceVersion != "2.0.0" {
		t.Fatal("inflight selection changed with traffic")
	}
	newSelector, _ := router.Match("POST", "/api/auth/login")
	resolvedRoute, _ = newSelector.Select(1)
	if resolvedRoute.ServiceVersion != "1.0.0" || newSelector.NeedsIdentity() {
		t.Fatal("canary withdrawal not effective")
	}
}

func TestCanaryMissingEndpointDoesNotFallback(t *testing.T) {
	router := NewRouter()
	v1, v2 := authManifest(t, "1.0.0"), authManifest(t, "2.0.0")
	v2.Routes[0].Path = "/api/auth/new-only"
	catalog, incoming := contracts(v1, v2)
	if err := router.replace(catalog, incoming, canaryTraffic("2.0.0", 100)); err != nil {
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
		selector, found := router.Match("POST", tc.path)
		if !found {
			t.Fatal("owner not found")
		}
		_, found = selector.Select(tc.user)
		if found != tc.found {
			t.Fatal("version fallback", tc)
		}
	}
}

func TestConcurrentCanaryChangesKeepRuleAndContractTogether(t *testing.T) {
	router := NewRouter()
	v1, v2, v3 := authManifest(t, "1.0.0"), authManifest(t, "2.0.0"), authManifest(t, "3.0.0")
	v2.Routes[0].Backend.Dubbo.MethodName = "second"
	v3.Routes[0].Backend.Dubbo.MethodName = "third"
	catalog, incoming := contracts(v1, v2, v3)
	if err := router.replace(catalog, incoming, canaryTraffic("2.0.0", 0, "1")); err != nil {
		t.Fatal(err)
	}
	var readers sync.WaitGroup
	for range 4 {
		readers.Go(func() {
			for range 3000 {
				selector, found := router.Match("POST", "/api/auth/login")
				if !found {
					t.Error("lost route")
					return
				}
				a, _ := selector.Select(1)
				b, _ := selector.Select(2)
				if !((a.ServiceVersion == "2.0.0" && a.Route.Backend.Dubbo.MethodName == "second" && b.ServiceVersion == "1.0.0") ||
					(a.ServiceVersion == "1.0.0" && b.ServiceVersion == "3.0.0" && b.Route.Backend.Dubbo.MethodName == "third")) {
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
		if err := router.replace(catalog, incoming, traffic); err != nil {
			t.Fatal(err)
		}
	}
	readers.Wait()
}

func TestCompilationFailureKeepsPublishedPlanAndPinnedSelector(t *testing.T) {
	router := NewRouter()
	router.SetCompiler(func(resolved ResolvedRoute) (http.Handler, error) {
		if resolved.Route.Behavior.RequestAdapter == "unknown.v1" {
			return nil, fmt.Errorf("unknown adapter")
		}
		version := resolved.ServiceVersion
		return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { _, _ = io.WriteString(w, version) }), nil
	})
	first := authManifest(t, "1.0.0")
	catalog, incoming := contracts(first)
	if err := router.replace(catalog, incoming, defaultTraffic("1.0.0")); err != nil {
		t.Fatal(err)
	}
	pinned, _ := router.Match("POST", "/api/auth/login")
	bad := authManifest(t, "2.0.0")
	bad.Routes[0].Behavior.RequestAdapter = "unknown.v1"
	catalog, incoming = contracts(first, bad)
	if err := router.replace(catalog, incoming, defaultTraffic("2.0.0")); err == nil {
		t.Fatal("invalid compiled snapshot accepted")
	}
	resolved, _ := lookup(router, "POST", "/api/auth/login")
	if resolved.ServiceVersion != "1.0.0" {
		t.Fatal("old snapshot discarded")
	}
	good := authManifest(t, "2.0.0")
	catalog, incoming = contracts(first, good)
	if err := router.replace(catalog, incoming, defaultTraffic("2.0.0")); err != nil {
		t.Fatal(err)
	}
	old, _ := pinned.Select(0)
	out := httptest.NewRecorder()
	old.ExecutionPlan.ServeHTTP(out, httptest.NewRequest("POST", "/api/auth/login", nil))
	if out.Body.String() != "1.0.0" {
		t.Fatal("in-flight request changed plan")
	}
	fresh, _ := lookup(router, "POST", "/api/auth/login")
	if fresh.ServiceVersion != "2.0.0" {
		t.Fatal("new snapshot not published")
	}
}

func BenchmarkDispatch(b *testing.B) {
	manifest, err := ParseManifest(authDataID, authJSON)
	if err != nil {
		b.Fatal(err)
	}
	catalog, manifests := contracts(manifest)
	router := NewRouter()
	if err = router.replace(catalog, manifests, defaultTraffic("1.0.0")); err != nil {
		b.Fatal(err)
	}
	for _, fast := range []bool{false, true} {
		b.Run(fmt.Sprintf("dispatch=%v", fast), func(b *testing.B) {
			b.ReportAllocs()
			for b.Loop() {
				selector, _ := router.Match("POST", "/api/auth/login")
				if fast {
					SelectForDispatch(selector, 0)
				} else {
					selector.Select(0)
				}
			}
		})
	}
}
