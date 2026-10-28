package route

import (
	"sync"
	"testing"
)

func TestWholeSnapshotReplacementAndRevisionRules(t *testing.T) {
	store := NewStore()
	catalog := Catalog{SchemaVersion: 1, DataIDs: []string{authDataID}}
	first := authManifest(t, 1)
	if err := store.replace(catalog, map[string]Manifest{authDataID: first}); err != nil {
		t.Fatal(err)
	}
	second := authManifest(t, 2)
	second.Routes[0].Path = "/api/auth/new-login"
	if err := store.replace(catalog, map[string]Manifest{authDataID: second}); err != nil {
		t.Fatal(err)
	}
	if _, found := store.Lookup("POST", "/api/auth/login"); found {
		t.Fatal("removed endpoint remains exposed")
	}
	if err := store.replace(catalog, map[string]Manifest{authDataID: first}); err != nil {
		t.Fatal(err)
	}
	if _, found := store.Lookup("POST", "/api/auth/new-login"); !found {
		t.Fatal("older revision overwrote newer route")
	}
	if err := store.replace(catalog, map[string]Manifest{authDataID: second}); err != nil {
		t.Fatal("identical revision/content should be accepted", err)
	}
	conflict := authManifest(t, 2)
	if err := store.replace(catalog, map[string]Manifest{authDataID: conflict}); err == nil {
		t.Fatal("same revision with different content accepted")
	}
	if _, found := store.Lookup("POST", "/api/auth/new-login"); !found {
		t.Fatal("rejected update changed the active table")
	}
	second.ReleaseRevision = 3
	second.Routes = []Route{}
	if err := store.replace(catalog, map[string]Manifest{authDataID: second}); err != nil {
		t.Fatal(err)
	}
	if count, pending := store.Summary(); count != 0 || len(pending) != 0 {
		t.Fatal("positive revision empty snapshot must remove routes and not be pending")
	}
}

func TestConflictingServicesAndCatalogRemoval(t *testing.T) {
	store := NewStore()
	auth := authManifest(t, 1)
	user := authManifest(t, 1)
	user.ServiceName = "group-buy-market-user"
	userID := user.ServiceName + manifestSuffix
	catalog := Catalog{SchemaVersion: 1, DataIDs: []string{authDataID}}
	if err := store.replace(catalog, map[string]Manifest{authDataID: auth}); err != nil {
		t.Fatal(err)
	}
	catalog.DataIDs = append(catalog.DataIDs, userID)
	if err := store.replace(catalog, map[string]Manifest{authDataID: auth, userID: user}); err == nil {
		t.Fatal("cross-service duplicate route accepted")
	}
	if count, _ := store.Summary(); count != 1 {
		t.Fatal("failed update destroyed current snapshot")
	}
	if err := store.replace(Catalog{SchemaVersion: 1, DataIDs: []string{}}, map[string]Manifest{}); err != nil {
		t.Fatal(err)
	}
	if count, _ := store.Summary(); count != 0 {
		t.Fatal("catalog removal did not remove routes")
	}
}

func TestPlaceholderAndImmutableSnapshots(t *testing.T) {
	store := NewStore()
	catalog := Catalog{SchemaVersion: 1, DataIDs: []string{authDataID}}
	placeholder := Manifest{SchemaVersion: 1, ServiceName: "group-buy-market-auth", Routes: []Route{}}
	if err := store.replace(catalog, map[string]Manifest{authDataID: placeholder}); err != nil {
		t.Fatal(err)
	}
	if count, pending := store.Summary(); count != 0 || len(pending) != 1 {
		t.Fatal("placeholder must be reported as pending")
	}
	manifest := authManifest(t, 1)
	if err := store.replace(catalog, map[string]Manifest{authDataID: manifest}); err != nil {
		t.Fatal(err)
	}
	manifest.Routes[0].ParameterTypes[0] = "mutated.input"
	entry, _ := store.Lookup("POST", "/api/auth/login")
	entry.Route.ParameterTypes[0] = "mutated.output"
	entry, _ = store.Lookup("POST", "/api/auth/login")
	if entry.Route.ParameterTypes[0] != "com.github.chenzm77.auth.api.dto.PhoneCodeAuthRequestDTO" {
		t.Fatal("caller changed immutable snapshot")
	}
}

func TestConcurrentLookupsDuringUpdates(t *testing.T) {
	store := NewStore()
	catalog := Catalog{SchemaVersion: 1, DataIDs: []string{authDataID}}
	manifest := authManifest(t, 1)
	if err := store.replace(catalog, map[string]Manifest{authDataID: manifest}); err != nil {
		t.Fatal(err)
	}
	var readers sync.WaitGroup
	for range 4 {
		readers.Go(func() {
			for range 2000 {
				entry, found := store.Lookup("POST", "/api/auth/login")
				if !found || entry.Route.MethodName != "login" {
					t.Error("reader observed a partial snapshot")
					return
				}
			}
		})
	}
	for revision := int64(2); revision <= 100; revision++ {
		manifest.ReleaseRevision = revision
		if err := store.replace(catalog, map[string]Manifest{authDataID: manifest}); err != nil {
			t.Fatal(err)
		}
	}
	readers.Wait()
}
