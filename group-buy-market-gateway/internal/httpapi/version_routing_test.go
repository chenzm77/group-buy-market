package httpapi

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// 用实际 Synchronizer/Router 接入 HTTP 主流程，配置源和 RPC 对端留在内存中。
type routingConfigSource struct {
	mu        sync.Mutex
	values    map[string]string
	listeners map[string]func()
}

func (s *routingConfigSource) Get(id string) (string, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	value, found := s.values[id]
	if !found {
		return "", fmt.Errorf("missing %s", id)
	}
	return value, nil
}
func (s *routingConfigSource) Listen(id string, changed func()) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.listeners[id] = changed
	return nil
}
func (s *routingConfigSource) CancelListen(id string) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	delete(s.listeners, id)
	return nil
}
func (s *routingConfigSource) set(id, value string) {
	s.mu.Lock()
	s.values[id] = value
	changed := s.listeners[id]
	s.mu.Unlock()
	if changed != nil {
		changed()
	}
}

func TestVersionSwitchControlsHTTPContractAndKeepsInflightRequest(t *testing.T) {
	encode := func(value any) string {
		data, err := json.Marshal(value)
		if err != nil {
			t.Fatal(err)
		}
		return string(data)
	}
	manifest := func(version string, access route.Access) route.Manifest {
		return route.Manifest{SchemaVersion: 3, ServiceName: "demo", ServiceVersion: version, Routes: []route.Route{{
			Path: "/api/demo/run", HTTPMethod: "POST", Access: access, Backend: route.Backend{Type: "dubbo", Dubbo: &route.DubboBackend{InterfaceName: "example.Demo", DubboGroup: "", DubboVersion: version, MethodName: "run",
				ParameterTypes: []string{"example.RequestV" + strings.ReplaceAll(version, ".", "")}}}, Behavior: route.DefaultBehavior(),
		}}}
	}
	old := manifest("1.0.0", route.Public)
	old.Routes = append(old.Routes, old.Routes[0])
	old.Routes[1].Path = "/api/demo/old-only"
	source := &routingConfigSource{values: map[string]string{
		"catalog.json":                encode(route.Catalog{SchemaVersion: 2, DataIDs: []string{"demo-gateway-api-1.0.0.json", "demo-gateway-api-2.0.0.json"}}),
		"traffic.json":                `{"schemaVersion":1,"services":{"demo":{"defaultVersion":"1.0.0"}}}`,
		"demo-gateway-api-1.0.0.json": encode(old),
		"demo-gateway-api-2.0.0.json": encode(manifest("2.0.0", route.Login)),
	}, listeners: make(map[string]func())}
	started, release := make(chan struct{}), make(chan struct{})
	var releaseOnce sync.Once
	unblock := func() { releaseOnce.Do(func() { close(release) }) }
	var calls atomic.Int32
	rpcClient := invokeFunc(func(ctx context.Context, resolvedRoute route.ResolvedRoute, args []any) (any, error) {
		if calls.Add(1) == 1 {
			close(started)
			<-release
		}
		if len(args) != 1 || args[0].(map[string]any)["value"] != "hello" {
			t.Error("selected contract arguments not propagated", args)
		}
		if resolvedRoute.ServiceVersion != resolvedRoute.Route.Backend.Dubbo.DubboVersion {
			t.Error("mixed version", resolvedRoute)
		}
		return map[string]any{"version": resolvedRoute.ServiceVersion, "parameterType": resolvedRoute.Route.Backend.Dubbo.ParameterTypes[0]}, nil
	})
	authenticator := auth.New(sessionFinder(func(context.Context, string) (*auth.Session, error) {
		return &auth.Session{SessionID: "valid", UserID: 1, Role: "USER"}, nil
	}))
	router := route.NewRouter()
	registry := NewRegistry(false, nil, rpcClient, nil)
	router.SetCompiler(registry.Compile)
	synchronizer, err := route.StartSynchronizer(context.Background(), source, router, "catalog.json", "traffic.json", slog.New(slog.NewTextHandler(io.Discard, nil)))
	if err != nil {
		t.Fatal(err)
	}
	defer synchronizer.Close()
	defer unblock()
	handler := NewGatewayRoutingHandler(router, authenticator)
	request := func(path string, loggedIn bool) *http.Request {
		r := httptest.NewRequest("POST", path, strings.NewReader(`{"value":"hello"}`))
		r.Header.Set("Content-Type", "application/json")
		if loggedIn {
			r.AddCookie(&http.Cookie{Name: "sessionId", Value: "valid"})
		}
		return r
	}
	first := httptest.NewRecorder()
	finished := make(chan struct{})
	go func() { defer close(finished); handler.ServeHTTP(first, request("/api/demo/run", false)) }()
	select {
	case <-started:
	case <-time.After(3 * time.Second):
		t.Fatal("initial request did not reach RPC")
	}
	source.set("traffic.json", `{"schemaVersion":1,"services":{"demo":{"defaultVersion":"2.0.0"}}}`)
	deadline := time.Now().Add(3 * time.Second)
	for {
		selector, _ := router.Match("POST", "/api/demo/run")
		resolvedRoute, _ := selector.Select(0)
		if resolvedRoute.ServiceVersion == "2.0.0" {
			break
		}
		if time.Now().After(deadline) {
			t.Fatal("default version did not switch")
		}
		time.Sleep(time.Millisecond)
	}
	anonymous := httptest.NewRecorder()
	handler.ServeHTTP(anonymous, request("/api/demo/run", false))
	if anonymous.Code != 401 || calls.Load() != 1 {
		t.Fatal("new version did not apply LOGIN policy", anonymous.Code)
	}
	second := httptest.NewRecorder()
	handler.ServeHTTP(second, request("/api/demo/run", true))
	if second.Code != 200 || !strings.Contains(second.Body.String(), `"version":"2.0.0"`) || !strings.Contains(second.Body.String(), "example.RequestV200") {
		t.Fatalf("new contract not invoked: %d %s", second.Code, second.Body.String())
	}
	missing := httptest.NewRecorder()
	handler.ServeHTTP(missing, request("/api/demo/old-only", true))
	if missing.Code != 404 || calls.Load() != 2 {
		t.Fatal("missing endpoint fell back to old version")
	}
	unblock()
	select {
	case <-finished:
	case <-time.After(3 * time.Second):
		t.Fatal("inflight request did not finish")
	}
	if first.Code != 200 || !strings.Contains(first.Body.String(), `"version":"1.0.0"`) || !strings.Contains(first.Body.String(), "example.RequestV100") {
		t.Fatalf("inflight request lost original contract: %d %s", first.Code, first.Body.String())
	}
}
