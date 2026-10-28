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

type fakeSource struct {
	mu        sync.Mutex
	content   map[string]string
	listeners map[string]func()
	reads     map[string]int
	failures  map[string]bool
	onListen  func(string)
}

func newFakeSource(t *testing.T) *fakeSource {
	return &fakeSource{
		content: map[string]string{
			catalogDataID: encode(t, Catalog{SchemaVersion: 1, DataIDs: []string{authDataID}}),
			authDataID:    authJSON,
		},
		listeners: make(map[string]func()), reads: make(map[string]int), failures: make(map[string]bool),
	}
}

func (s *fakeSource) Get(dataID string) (string, error) {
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

func (s *fakeSource) Listen(dataID string, onChange func()) error {
	s.mu.Lock()
	s.listeners[dataID] = onChange
	s.mu.Unlock()
	if s.onListen != nil {
		s.onListen(dataID)
	}
	return nil
}

func (s *fakeSource) CancelListen(dataID string) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	delete(s.listeners, dataID)
	return nil
}

func (s *fakeSource) set(dataID, content string, fail bool) {
	s.mu.Lock()
	s.content[dataID] = content
	s.failures[dataID] = fail
	callback := s.listeners[dataID]
	s.mu.Unlock()
	if callback != nil {
		callback()
	}
}

func (s *fakeSource) readCount(dataID string) int {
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

func TestWatcherUpdatesRetainsLastGoodAndRecovers(t *testing.T) {
	source := newFakeSource(t)
	store := NewStore()
	watcher, err := StartWatcher(context.Background(), source, store, catalogDataID, quietLogger())
	if err != nil {
		t.Fatal(err)
	}
	defer watcher.Close()
	if entry, found := store.Lookup("POST", "/api/auth/login"); !found || entry.Route.MethodName != "login" {
		t.Fatal("initial route not loaded")
	}
	for _, failure := range []struct {
		content string
		network bool
	}{
		{"not valid JSON", false},
		{"", false}, // 删除配置不等于合法的正版本空清单。
		{authJSON, true},
	} {
		before := source.readCount(authDataID)
		source.set(authDataID, failure.content, failure.network)
		eventually(t, func() bool { return source.readCount(authDataID) > before })
		if _, found := store.Lookup("POST", "/api/auth/login"); !found {
			t.Fatal("bad remote update removed valid route")
		}
	}
	updated := authManifest(t, 2)
	updated.Routes[0].Path = "/api/auth/new-login"
	source.set(authDataID, encode(t, updated), false)
	eventually(t, func() bool {
		_, found := store.Lookup("POST", "/api/auth/new-login")
		return found
	})
	if _, found := store.Lookup("POST", "/api/auth/login"); found {
		t.Fatal("whole snapshot replacement left old route behind")
	}
}

func TestWatcherReconcilesCatalogAndClosesSubscriptions(t *testing.T) {
	source := newFakeSource(t)
	store := NewStore()
	watcher, err := StartWatcher(context.Background(), source, store, catalogDataID, quietLogger())
	if err != nil {
		t.Fatal(err)
	}
	defer watcher.Close()
	user := authManifest(t, 1)
	user.ServiceName = "group-buy-market-user"
	user.Routes[0].Path = "/api/users/profile"
	user.Routes[0].Access = Login
	userID := user.ServiceName + manifestSuffix
	source.set(userID, encode(t, user), false)
	source.set(catalogDataID, encode(t, Catalog{SchemaVersion: 1, DataIDs: []string{authDataID, userID}}), false)
	eventually(t, func() bool { count, _ := store.Summary(); return count == 2 })
	source.set(catalogDataID, encode(t, Catalog{SchemaVersion: 1, DataIDs: []string{userID}}), false)
	eventually(t, func() bool {
		source.mu.Lock()
		defer source.mu.Unlock()
		_, stillListening := source.listeners[authDataID]
		return !stillListening
	})
	if _, found := store.Lookup("POST", "/api/auth/login"); found {
		t.Fatal("removed service still has active routes")
	}
	watcher.Close()
	source.mu.Lock()
	defer source.mu.Unlock()
	if len(source.listeners) != 0 {
		t.Fatal("watcher leaked subscriptions")
	}
}

func TestSubscribeBeforeInitialReadDoesNotLoseUpdate(t *testing.T) {
	source := newFakeSource(t)
	updated := authManifest(t, 2)
	updated.Routes[0].Path = "/api/auth/new-login"
	content := encode(t, updated)
	source.onListen = func(dataID string) {
		if dataID == authDataID {
			source.set(dataID, content, false)
		}
	}
	store := NewStore()
	watcher, err := StartWatcher(context.Background(), source, store, catalogDataID, quietLogger())
	if err != nil {
		t.Fatal(err)
	}
	defer watcher.Close()
	if _, found := store.Lookup("POST", "/api/auth/new-login"); !found {
		t.Fatal("update during subscription was lost")
	}
}

func TestInitialFailureCleansUpAndPlaceholderCanStart(t *testing.T) {
	source := newFakeSource(t)
	source.content[authDataID] = "{}"
	if _, err := StartWatcher(context.Background(), source, NewStore(), catalogDataID, quietLogger()); err == nil {
		t.Fatal("invalid initial contract accepted")
	}
	if len(source.listeners) != 0 {
		t.Fatal("startup failure leaked subscriptions")
	}
	source.content[authDataID] = encode(t, Manifest{
		SchemaVersion: 1, ServiceName: "group-buy-market-auth", ReleaseRevision: 0, Routes: []Route{},
	})
	store := NewStore()
	watcher, err := StartWatcher(context.Background(), source, store, catalogDataID, quietLogger())
	if err != nil {
		t.Fatal("startup should not require all Java services to have published already", err)
	}
	defer watcher.Close()
	if _, pending := store.Summary(); len(pending) != 1 {
		t.Fatal("placeholder was mistaken for published service")
	}
}
