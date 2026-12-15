package route

import (
	"context"
	"fmt"
	"io"
	"log/slog"
	"sync"
	"testing"
	"time"
)

type fakeConfigSource struct {
	mu        sync.Mutex
	content   map[string]string
	listeners map[string]func()
	reads     map[string]int
	failures  map[string]bool
	onListen  func(string)
}

func newFakeConfigSource(t *testing.T) *fakeConfigSource {
	return &fakeConfigSource{
		content: map[string]string{
			catalogDataID: encode(t, Catalog{SchemaVersion: 2, DataIDs: []string{authDataID}}),
			authDataID:    authJSON,
			trafficDataID: encode(t, defaultTraffic("1.0.0")),
		},
		listeners: make(map[string]func()), reads: make(map[string]int), failures: make(map[string]bool),
	}
}

func (s *fakeConfigSource) Get(dataID string) (string, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.reads[dataID]++
	if s.failures[dataID] {
		return "", fmt.Errorf("模拟 Nacos 暂不可用")
	}
	content, found := s.content[dataID]
	if !found {
		return "", fmt.Errorf("配置不存在")
	}
	return content, nil
}

func (s *fakeConfigSource) Listen(dataID string, onChange func()) error {
	s.mu.Lock()
	s.listeners[dataID] = onChange
	s.mu.Unlock()
	if s.onListen != nil {
		s.onListen(dataID)
	}
	return nil
}

func (s *fakeConfigSource) CancelListen(dataID string) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	delete(s.listeners, dataID)
	return nil
}

func (s *fakeConfigSource) set(dataID, content string, fail bool) {
	s.mu.Lock()
	s.content[dataID] = content
	s.failures[dataID] = fail
	callback := s.listeners[dataID]
	s.mu.Unlock()
	if callback != nil {
		callback()
	}
}

func (s *fakeConfigSource) readCount(dataID string) int {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.reads[dataID]
}

func quietLogger() *slog.Logger {
	return slog.New(slog.NewTextHandler(io.Discard, nil))
}

func eventually(t *testing.T, condition func() bool) {
	t.Helper()
	deadline := time.NewTimer(3 * time.Second)
	defer deadline.Stop()
	ticker := time.NewTicker(time.Millisecond)
	defer ticker.Stop()
	for !condition() {
		select {
		case <-ticker.C:
		case <-deadline.C:
			t.Fatal("等待异步路由更新超时")
		}
	}
}

func startTestSynchronizer(t *testing.T, source *fakeConfigSource, router *Router) *Synchronizer {
	t.Helper()
	synchronizer, err := StartSynchronizer(context.Background(), source, router, catalogDataID, trafficDataID, quietLogger())
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(synchronizer.Close)
	return synchronizer
}

func TestSynchronizerLoadsNewVersionThenSwitchesAndRollsBack(t *testing.T) {
	source := newFakeConfigSource(t)
	router := NewRouter()
	startTestSynchronizer(t, source, router)
	v2 := authManifest(t, "2.0.0")
	v2.Routes[0].Path = "/api/auth/new-login"
	v2ID := manifestDataID(v2.ServiceName, v2.ServiceVersion)
	source.set(v2ID, encode(t, v2), false)
	catalog, _ := contracts(authManifest(t, "1.0.0"), v2)
	source.set(catalogDataID, encode(t, catalog), false)
	eventually(t, func() bool { versions, _ := router.Summary(); return versions == 2 })
	if resolvedRoute, found := lookup(router, "POST", "/api/auth/login"); !found || resolvedRoute.ServiceVersion != "1.0.0" {
		t.Fatal("registration changed traffic")
	}
	if _, found := lookup(router, "POST", "/api/auth/new-login"); found {
		t.Fatal("inactive version exposed endpoint")
	}
	source.set(trafficDataID, encode(t, defaultTraffic("2.0.0")), false)
	eventually(t, func() bool {
		resolvedRoute, found := lookup(router, "POST", "/api/auth/new-login")
		return found && resolvedRoute.ServiceVersion == "2.0.0"
	})
	if _, found := lookup(router, "POST", "/api/auth/login"); found {
		t.Fatal("old version fallback")
	}
	source.set(trafficDataID, encode(t, defaultTraffic("1.0.0")), false)
	eventually(t, func() bool {
		resolvedRoute, found := lookup(router, "POST", "/api/auth/login")
		return found && resolvedRoute.ServiceVersion == "1.0.0"
	})
}

func TestSynchronizerRetainsLastGoodOnInvalidContractsAndTraffic(t *testing.T) {
	source := newFakeConfigSource(t)
	router := NewRouter()
	startTestSynchronizer(t, source, router)
	changed := authManifest(t, "1.0.0")
	changed.Routes[0].Access = Admin
	for _, failure := range []struct {
		dataID, content string
		network         bool
	}{
		{authDataID, "not JSON", false},
		{authDataID, "", false},
		{authDataID, authJSON, true},
		{authDataID, encode(t, changed), false},
		{trafficDataID, "", false},
		{trafficDataID, encode(t, defaultTraffic("1.0.0")), true},
		{trafficDataID, encode(t, defaultTraffic("9.0.0")), false},
		{catalogDataID, `{"schemaVersion":1,"dataIds":[]}`, false},
	} {
		before := source.readCount(failure.dataID)
		source.set(failure.dataID, failure.content, failure.network)
		eventually(t, func() bool { return source.readCount(failure.dataID) > before })
		if resolvedRoute, found := lookup(router, "POST", "/api/auth/login"); !found || resolvedRoute.Route.Access != Public || resolvedRoute.ServiceVersion != "1.0.0" {
			t.Fatal("failed refresh changed live route", resolvedRoute)
		}
		// 每轮恢复配置，下一项只验证一个失败来源。
		source.set(authDataID, authJSON, false)
		source.set(trafficDataID, encode(t, defaultTraffic("1.0.0")), false)
		source.set(catalogDataID, encode(t, Catalog{SchemaVersion: 2, DataIDs: []string{authDataID}}), false)
	}
	// 后续合法的默认版本撤销仍能生效，故障不会卡住更新循环。
	source.set(trafficDataID, encode(t, noTraffic()), false)
	eventually(t, func() bool { _, found := lookup(router, "POST", "/api/auth/login"); return !found })
}

func TestSynchronizerWaitsForReferencedVersionAndKeepsSubscriptionsOnFailure(t *testing.T) {
	source := newFakeConfigSource(t)
	router := NewRouter()
	synchronizer := startTestSynchronizer(t, source, router)
	v2 := authManifest(t, "2.0.0")
	v2ID := manifestDataID(v2.ServiceName, v2.ServiceVersion)
	catalog, _ := contracts(v2)
	// 默认配置先改，目标尚未登记；运行中的旧快照仍然有效。
	source.set(trafficDataID, encode(t, defaultTraffic("2.0.0")), false)
	source.set(catalogDataID, encode(t, catalog), false)
	eventually(t, func() bool { return source.readCount(v2ID) > 0 })
	if resolvedRoute, found := lookup(router, "POST", "/api/auth/login"); !found || resolvedRoute.ServiceVersion != "1.0.0" {
		t.Fatal("partial configuration activated")
	}
	source.mu.Lock()
	_, oldSubscribed := source.listeners[authDataID]
	source.mu.Unlock()
	if !oldSubscribed {
		t.Fatal("failed update unsubscribed active contract")
	}
	source.set(v2ID, encode(t, v2), false)
	eventually(t, func() bool {
		resolvedRoute, found := lookup(router, "POST", "/api/auth/login")
		return found && resolvedRoute.ServiceVersion == "2.0.0"
	})
	eventually(t, func() bool { source.mu.Lock(); defer source.mu.Unlock(); return source.listeners[authDataID] == nil })
	synchronizer.Close()
	source.mu.Lock()
	defer source.mu.Unlock()
	if len(source.listeners) != 0 {
		t.Fatal("subscriptions leaked")
	}
}

func TestSubscribeBeforeInitialReadForTrafficAndManifests(t *testing.T) {
	for _, target := range []string{authDataID, trafficDataID} {
		t.Run(target, func(t *testing.T) {
			source := newFakeConfigSource(t)
			updated := authManifest(t, "1.0.0")
			updated.Routes[0].Path = "/api/auth/new-login"
			content := encode(t, updated)
			if target == trafficDataID {
				content = encode(t, noTraffic())
			}
			source.onListen = func(dataID string) {
				if dataID == target {
					source.set(dataID, content, false)
				}
			}
			router := NewRouter()
			startTestSynchronizer(t, source, router)
			if target == authDataID {
				if _, found := lookup(router, "POST", "/api/auth/new-login"); !found {
					t.Fatal("manifest update lost")
				}
			} else if _, found := lookup(router, "POST", "/api/auth/login"); found {
				t.Fatal("traffic update lost")
			}
		})
	}
}

func TestInitialFailureCleansUpAndEmptyCatalogCanStart(t *testing.T) {
	for _, dataID := range []string{catalogDataID, trafficDataID, authDataID} {
		source := newFakeConfigSource(t)
		source.content[dataID] = "{}"
		if _, err := StartSynchronizer(context.Background(), source, NewRouter(), catalogDataID, trafficDataID, quietLogger()); err == nil {
			t.Fatal("invalid initial config accepted", dataID)
		}
		if len(source.listeners) != 0 {
			t.Fatal("startup failure leaked subscriptions")
		}
	}
	source := newFakeConfigSource(t)
	catalog, _ := contracts()
	source.content[catalogDataID] = encode(t, catalog)
	source.content[trafficDataID] = encode(t, noTraffic())
	router := NewRouter()
	startTestSynchronizer(t, source, router)
	if versions, routes := router.Summary(); versions != 0 || routes != 0 {
		t.Fatal("empty startup is not empty")
	}
	// 服务后启动登记也能发现，但仍需要明确启用。
	source.set(catalogDataID, encode(t, Catalog{SchemaVersion: 2, DataIDs: []string{authDataID}}), false)
	eventually(t, func() bool { versions, _ := router.Summary(); return versions == 1 })
	if _, found := lookup(router, "POST", "/api/auth/login"); found {
		t.Fatal("default version guessed")
	}
	source.set(trafficDataID, encode(t, defaultTraffic("1.0.0")), false)
	eventually(t, func() bool { _, found := lookup(router, "POST", "/api/auth/login"); return found })
}

func TestSynchronizerRetriesFailedRefreshWithoutAnotherNotification(t *testing.T) {
	source := newFakeConfigSource(t)
	router := NewRouter()
	startTestSynchronizer(t, source, router)
	before := source.readCount(trafficDataID)
	source.set(trafficDataID, encode(t, noTraffic()), true)
	eventually(t, func() bool { return source.readCount(trafficDataID) > before })
	// 模拟网络恢复：不发送配置变化事件，必须靠既有的 5 秒重试恢复。
	source.mu.Lock()
	source.failures[trafficDataID] = false
	source.mu.Unlock()
	deadline := time.NewTimer(8 * time.Second)
	defer deadline.Stop()
	ticker := time.NewTicker(10 * time.Millisecond)
	defer ticker.Stop()
	for {
		if _, found := lookup(router, "POST", "/api/auth/login"); !found {
			return
		}
		select {
		case <-ticker.C:
		case <-deadline.C:
			t.Fatal("failed refresh did not retry")
		}
	}
}

func TestSynchronizerCanaryActivationWithdrawalAndPromotion(t *testing.T) {
	source := newFakeConfigSource(t)
	v2 := authManifest(t, "2.0.0")
	v2ID := manifestDataID(v2.ServiceName, v2.ServiceVersion)
	catalog, _ := contracts(authManifest(t, "1.0.0"), v2)
	source.content[catalogDataID] = encode(t, catalog)
	source.content[v2ID] = encode(t, v2)
	router := NewRouter()
	startTestSynchronizer(t, source, router)
	version := func(user int64) string {
		selector, found := router.Match("POST", "/api/auth/login")
		if !found {
			return ""
		}
		resolvedRoute, _ := selector.Select(user)
		return resolvedRoute.ServiceVersion
	}
	source.set(trafficDataID, encode(t, canaryTraffic("2.0.0", 0, "1")), false)
	eventually(t, func() bool { return version(1) == "2.0.0" })
	if version(0) != "1.0.0" || version(2) != "1.0.0" {
		t.Fatal("allowlist split failed")
	}
	before := source.readCount(trafficDataID)
	source.set(trafficDataID, encode(t, canaryTraffic("9.0.0", 100)), false)
	eventually(t, func() bool { return source.readCount(trafficDataID) > before })
	if version(1) != "2.0.0" || version(2) != "1.0.0" {
		t.Fatal("invalid gray rule replaced working snapshot")
	}
	source.set(trafficDataID, encode(t, defaultTraffic("1.0.0")), false)
	eventually(t, func() bool { return version(1) == "1.0.0" })
	source.set(trafficDataID, encode(t, canaryTraffic("2.0.0", 100)), false)
	eventually(t, func() bool { return version(2) == "2.0.0" })
	if version(0) != "1.0.0" {
		t.Fatal("anonymous included in percentage")
	}
	source.set(trafficDataID, encode(t, defaultTraffic("2.0.0")), false)
	eventually(t, func() bool { return version(0) == "2.0.0" })
}

func TestDormantInvalidManifestDoesNotBlockStartupOrOtherChanges(t *testing.T) {
	source := newFakeConfigSource(t)
	first, second, broken := authManifest(t, "1.0.0"), authManifest(t, "1.1.0"), authManifest(t, "1.2.0")
	catalog, _ := contracts(first, second, broken)
	source.content[catalogDataID] = encode(t, catalog)
	secondID := manifestDataID(second.ServiceName, second.ServiceVersion)
	brokenID := manifestDataID(broken.ServiceName, broken.ServiceVersion)
	source.content[secondID] = encode(t, second)
	source.content[brokenID] = "broken"
	router := NewRouter()
	startTestSynchronizer(t, source, router)
	version := func() string { r, _ := lookup(router, "POST", "/api/auth/login"); return r.ServiceVersion }
	source.set(trafficDataID, encode(t, defaultTraffic("1.1.0")), false)
	eventually(t, func() bool { return version() == "1.1.0" })
	if source.readCount(brokenID) != 0 {
		t.Fatal("inactive contract read")
	}
	source.set(trafficDataID, encode(t, defaultTraffic("1.2.0")), false)
	eventually(t, func() bool { return source.readCount(brokenID) > 0 })
	if version() != "1.1.0" {
		t.Fatal("broken target activated")
	}
	first.Routes[0].Access = Admin
	source.set(authDataID, encode(t, first), false)
	before := source.readCount(authDataID)
	source.set(trafficDataID, encode(t, defaultTraffic("1.0.0")), false)
	eventually(t, func() bool { return source.readCount(authDataID) > before })
	if version() != "1.1.0" {
		t.Fatal("same-version mutation accepted after withdrawal")
	}
}
