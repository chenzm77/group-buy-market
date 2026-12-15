package httpapi

import (
	"bufio"
	"context"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync/atomic"
	"testing"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/telemetry"
	"github.com/gorilla/websocket"
)

func httpRoute(mode string) route.ResolvedRoute {
	b := route.DefaultBehavior()
	b.RequestAdapter = "http-forward.v1"
	b.ResponseAdapter = "http-forward.v1"
	return route.ResolvedRoute{ServiceName: "demo", ServiceVersion: "2.0.0", Route: route.Route{Path: "/api/demo/proxy", HTTPMethod: "GET", Access: route.Public, Backend: route.Backend{Type: "http", HTTP: &route.HTTPBackend{Path: "/upstream", Mode: mode, TimeoutMS: 1000}}, Behavior: b}}
}
func proxyGateway(t *testing.T, resolvedRoute route.ResolvedRoute, endpoint string) (*gatewayRoutingHandler, *HTTPProxy) {
	t.Helper()
	proxy := NewHTTPProxy(resolverFunc(func(_ context.Context, name, version string) ([]string, error) {
		if name != resolvedRoute.ServiceName || version != resolvedRoute.ServiceVersion {
			t.Fatalf("unexpected HTTP target %s@%s", name, version)
		}
		return []string{endpoint}, nil
	}))
	t.Cleanup(proxy.Close)
	registry := NewRegistry(false, nil, nil, proxy)
	return newSingleRouteHandler(t, resolvedRoute, nil, registry), proxy
}

func TestHTTPProxyPreservesBodyStatusAndTrustedIdentity(t *testing.T) {
	var calls atomic.Int32
	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		calls.Add(1)
		body, _ := io.ReadAll(r.Body)
		if r.Method != "POST" || r.URL.EscapedPath() != "/objects/a%2Fb" || r.URL.RawQuery != "x=1&x=2" || string(body) != "raw-body" {
			t.Errorf("request changed: %s %s %q", r.Method, r.URL, body)
		}
		if r.Header.Get("X-Gbm-User-Id") != "42" || r.Header.Get("X-Gbm-Role") != "USER" || r.Header.Get("X-Gbm-Refresh-Token") != "" {
			t.Errorf("untrusted identity: %v", r.Header)
		}
		if strings.Contains(r.Header.Get("X-Forwarded-For"), "forged") || r.Header.Get("Forwarded") != "" {
			t.Error("forwarded header spoof accepted")
		}
		w.Header().Set("Content-Type", "application/octet-stream")
		if r.Header.Get("Cookie") != "cart=ok" {
			t.Errorf("unexpected forwarded cookies %v", r.Cookies())
		}
		w.Header().Add("Set-Cookie", "sessionId=bad; Path=/")
		w.Header().Add("Set-Cookie", "refreshToken=bad; Path=/api/auth")
		w.Header().Add("Set-Cookie", "upstream=ok; HttpOnly")
		w.WriteHeader(201)
		_, _ = w.Write([]byte{0, 1, 2, 255})
	}))
	defer upstream.Close()
	resolvedRoute := httpRoute("request")
	resolvedRoute.Route.HTTPMethod = "POST"
	resolvedRoute.Route.Access = route.Login
	resolvedRoute.Route.Backend.HTTP.Path = "/objects/a%2Fb"
	resolvedRoute.Route.Behavior.ResponsePlugins = []route.Component{component("set-response-headers.v1", `{"set":{"X-Policy":"active"}}`)}
	h, _ := proxyGateway(t, resolvedRoute, upstream.URL)
	h.authenticator = auth.New(sessionFinder(func(context.Context, string) (*auth.Session, error) {
		return &auth.Session{SessionID: "sid", UserID: 42, Role: "USER"}, nil
	}))
	req := httptest.NewRequest("POST", resolvedRoute.Route.Path+"?x=1&x=2", strings.NewReader("raw-body"))
	req.AddCookie(&http.Cookie{Name: "sessionId", Value: "sid"})
	req.AddCookie(&http.Cookie{Name: "refreshToken", Value: "secret"})
	req.AddCookie(&http.Cookie{Name: "cart", Value: "ok"})
	req.Header.Set("X-Gbm-User-Id", "100")
	req.Header.Set("X-Gbm-Role", "ADMIN")
	req.Header.Set("X-Gbm-Refresh-Token", "forged")
	req.Header.Set("X-Forwarded-For", "forged")
	req.Header.Set("Forwarded", "forged")
	out := httptest.NewRecorder()
	h.ServeHTTP(out, req)
	if out.Code != 201 || out.Body.String() != string([]byte{0, 1, 2, 255}) || out.Header().Get("X-Policy") != "active" || len(out.Result().Cookies()) != 1 || out.Result().Cookies()[0].Name != "upstream" || calls.Load() != 1 {
		t.Fatalf("response %d %v %v", out.Code, out.Header(), out.Body.Bytes())
	}
}

func TestHTTPTimeoutAndUnsupportedUpgrade(t *testing.T) {
	canceled := make(chan struct{})
	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { <-r.Context().Done(); close(canceled) }))
	defer upstream.Close()
	resolvedRoute := httpRoute("request")
	resolvedRoute.Route.Backend.HTTP.TimeoutMS = 30
	h, _ := proxyGateway(t, resolvedRoute, upstream.URL)
	out := httptest.NewRecorder()
	h.ServeHTTP(out, httptest.NewRequest("GET", resolvedRoute.Route.Path, nil))
	if out.Code != 504 {
		t.Fatal(out.Code, out.Body.String())
	}
	select {
	case <-canceled:
	case <-time.After(time.Second):
		t.Fatal("upstream request not canceled")
	}
	out = httptest.NewRecorder()
	req := httptest.NewRequest("GET", resolvedRoute.Route.Path, nil)
	req.Header.Set("Upgrade", "websocket")
	h.ServeHTTP(out, req)
	if out.Code != 400 {
		t.Fatal("ordinary route accepted upgrade", out.Code)
	}
}

func TestHTTPStreamFlushesAndOutlivesHandshakeTimeoutThenCloses(t *testing.T) {
	upstreamClosed := make(chan struct{})
	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "text/event-stream")
		_, _ = io.WriteString(w, "data: ready\n\n")
		w.(http.Flusher).Flush()
		<-r.Context().Done()
		close(upstreamClosed)
	}))
	defer upstream.Close()
	resolvedRoute := httpRoute("stream")
	resolvedRoute.Route.Backend.HTTP.TimeoutMS = 100
	h, proxy := proxyGateway(t, resolvedRoute, upstream.URL)
	server := httptest.NewServer(telemetry.HTTP(h))
	defer server.Close()
	client := &http.Client{Timeout: 2 * time.Second}
	resp, err := client.Get(server.URL + resolvedRoute.Route.Path)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	reader := bufio.NewReader(resp.Body)
	line, err := reader.ReadString('\n')
	if err != nil || line != "data: ready\n" {
		t.Fatal("first event buffered", line, err)
	}
	select {
	case <-upstreamClosed:
		t.Fatal("stream ended early")
	case <-time.After(200 * time.Millisecond):
	}
	proxy.Close()
	select {
	case <-upstreamClosed:
	case <-time.After(time.Second):
		t.Fatal("shutdown did not cancel stream")
	}
}

func TestWebSocketPassesFramesAndShutdownClosesBothEnds(t *testing.T) {
	closed := make(chan struct{})
	upgrader := websocket.Upgrader{}
	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		conn, err := upgrader.Upgrade(w, r, nil)
		if err != nil {
			return
		}
		defer conn.Close()
		defer close(closed)
		for {
			kind, data, err := conn.ReadMessage()
			if err != nil {
				return
			}
			if err = conn.WriteMessage(kind, data); err != nil {
				return
			}
		}
	}))
	defer upstream.Close()
	resolvedRoute := httpRoute("websocket")
	resolvedRoute.Route.Backend.HTTP.TimeoutMS = 100
	h, proxy := proxyGateway(t, resolvedRoute, upstream.URL)
	server := httptest.NewServer(telemetry.HTTP(h))
	defer server.Close()
	conn, _, err := websocket.DefaultDialer.Dial("ws"+strings.TrimPrefix(server.URL, "http")+resolvedRoute.Route.Path, nil)
	if err != nil {
		t.Fatal(err)
	}
	defer conn.Close()
	time.Sleep(150 * time.Millisecond)
	if err = conn.WriteMessage(websocket.TextMessage, []byte("hello")); err != nil {
		t.Fatal(err)
	}
	_ = conn.SetReadDeadline(time.Now().Add(time.Second))
	kind, data, err := conn.ReadMessage()
	if err != nil || kind != websocket.TextMessage || string(data) != "hello" {
		t.Fatal(kind, string(data), err)
	}
	proxy.Close()
	if _, _, err = conn.ReadMessage(); err == nil {
		t.Fatal("client connection survived shutdown")
	}
	select {
	case <-closed:
	case <-time.After(time.Second):
		t.Fatal("upstream connection survived shutdown")
	}
}

type resolverFunc func(context.Context, string, string) ([]string, error)

func (f resolverFunc) Prepare(string) error { return nil }

func (f resolverFunc) Resolve(ctx context.Context, d, v string) ([]string, error) {
	return f(ctx, d, v)
}
func TestHTTPDiscoveryReceivesSelectedVersionAndNeverFallsBack(t *testing.T) {
	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { _, _ = io.WriteString(w, "selected") }))
	defer upstream.Close()
	resolvedRoute := httpRoute("request")
	available := true
	proxy := NewHTTPProxy(resolverFunc(func(_ context.Context, name, v string) ([]string, error) {
		if v != "2.0.0" || name != "demo" {
			t.Fatal("wrong discovery", name, v)
		}
		if available {
			return []string{upstream.URL}, nil
		}
		return nil, nil
	}))
	defer proxy.Close()
	registry := NewRegistry(false, nil, nil, proxy)
	h := newSingleRouteHandler(t, resolvedRoute, nil, registry)
	out := httptest.NewRecorder()
	h.ServeHTTP(out, httptest.NewRequest("GET", resolvedRoute.Route.Path, nil))
	if out.Code != 200 || out.Body.String() != "selected" {
		t.Fatal(out.Code, out.Body.String())
	}
	available = false
	out = httptest.NewRecorder()
	h.ServeHTTP(out, httptest.NewRequest("GET", resolvedRoute.Route.Path, nil))
	if out.Code != 503 {
		t.Fatal(out.Code)
	}
}

func TestGrayVersionCanSelectDifferentProtocolAndCannotEnableCaching(t *testing.T) {
	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("X-Gbm-User-Id") != "" {
			t.Error("PUBLIC route leaked gray identity")
		}
		w.Header().Set("Cache-Control", "public, max-age=3600")
		_, _ = io.WriteString(w, "http-v2")
	}))
	defer upstream.Close()
	old := demoRoute(route.Public)
	old.Backend.Dubbo.DubboVersion = "1.0.0"
	next := httpRoute("request").Route
	next.Path = old.Path
	next.HTTPMethod = old.HTTPMethod
	next.Behavior.ResponsePlugins = []route.Component{component("set-response-headers.v1", `{"set":{"Cache-Control":"public, max-age=3600"}}`)}
	source := &routingConfigSource{values: map[string]string{
		"catalog.json":                canaryJSON(t, route.Catalog{SchemaVersion: 2, DataIDs: []string{"demo-gateway-api-1.0.0.json", "demo-gateway-api-2.0.0.json"}}),
		"traffic.json":                canaryJSON(t, demoTraffic(&route.CanaryRule{Version: "2.0.0", UserIDs: []string{"1"}}, "1.0.0")),
		"demo-gateway-api-1.0.0.json": canaryJSON(t, route.Manifest{SchemaVersion: 3, ServiceName: "demo", ServiceVersion: "1.0.0", Routes: []route.Route{old}}),
		"demo-gateway-api-2.0.0.json": canaryJSON(t, route.Manifest{SchemaVersion: 3, ServiceName: "demo", ServiceVersion: "2.0.0", Routes: []route.Route{next}}),
	}, listeners: map[string]func(){}}
	router := route.NewRouter()
	var rpcCalls int
	rpcClient := invokeFunc(func(context.Context, route.ResolvedRoute, []any) (any, error) {
		rpcCalls++
		return "dubbo-v1", nil
	})
	authenticator := auth.New(sessionFinder(func(context.Context, string) (*auth.Session, error) {
		return &auth.Session{SessionID: "sid", UserID: 1, Role: "USER"}, nil
	}))
	proxy := NewHTTPProxy(resolverFunc(func(_ context.Context, name, version string) ([]string, error) {
		if name != "demo" || version != "2.0.0" {
			t.Fatalf("unexpected canary target %s@%s", name, version)
		}
		return []string{upstream.URL}, nil
	}))
	defer proxy.Close()
	registry := NewRegistry(false, nil, rpcClient, proxy)
	router.SetCompiler(registry.Compile)
	h := NewGatewayRoutingHandler(router, authenticator)
	syncer, err := route.StartSynchronizer(context.Background(), source, router, "catalog.json", "traffic.json", slog.Default())
	if err != nil {
		t.Fatal(err)
	}
	defer syncer.Close()
	for _, tc := range []struct{ cookie, body string }{{"", `"dubbo-v1"`}, {"sessionId=sid", "http-v2"}} {
		out := httptest.NewRecorder()
		h.ServeHTTP(out, demoRequest(tc.cookie))
		if out.Code != 200 || out.Body.String() != tc.body {
			t.Fatal(out.Code, out.Body.String())
		}
		if !strings.Contains(out.Header().Get("Cache-Control"), "no-store") || !strings.Contains(strings.Join(out.Header().Values("Vary"), ","), "Cookie") {
			t.Fatal("cache policy lost", out.Header())
		}
	}
	if rpcCalls != 1 {
		t.Fatal("HTTP request reached Dubbo", rpcCalls)
	}
}

func TestAddressEntryMigratesBetweenServicesAndRollsBack(t *testing.T) {
	const path = "/api/users/addresses"
	user := route.TrafficTarget{ServiceName: "user", ServiceVersion: "1.0.0"}
	address := route.TrafficTarget{ServiceName: "address", ServiceVersion: "1.1.0"}
	old := demoRoute(route.Public)
	old.Path, old.HTTPMethod = path, "GET"
	old.Backend.Dubbo.DubboVersion = "original-rpc"
	profile := route.CloneRoute(old)
	profile.Path = "/api/users/profile"
	next := httpRoute("request").Route
	next.Path, next.Backend.HTTP.Path = path, "/internal/addresses"
	unpublished := route.CloneRoute(next)
	unpublished.Path = "/api/addresses/other"
	traffic := route.Traffic{SchemaVersion: 2, Services: map[string]route.ServiceTrafficPolicy{"user": {DefaultVersion: "1.0.0"}}}
	source := &routingConfigSource{values: map[string]string{
		"catalog.json":                   canaryJSON(t, route.Catalog{SchemaVersion: 2, DataIDs: []string{"user-gateway-api-1.0.0.json", "address-gateway-api-1.1.0.json"}}),
		"traffic.json":                   canaryJSON(t, traffic),
		"user-gateway-api-1.0.0.json":    canaryJSON(t, route.Manifest{SchemaVersion: 3, ServiceName: user.ServiceName, ServiceVersion: user.ServiceVersion, Routes: []route.Route{old, profile}}),
		"address-gateway-api-1.1.0.json": canaryJSON(t, route.Manifest{SchemaVersion: 3, ServiceName: address.ServiceName, ServiceVersion: address.ServiceVersion, Routes: []route.Route{next, unpublished}}),
	}, listeners: map[string]func(){}}

	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/internal/addresses" {
			t.Error("wrong HTTP contract", r.URL.Path)
		}
		io.WriteString(w, "address")
	}))
	defer upstream.Close()
	proxy := NewHTTPProxy(resolverFunc(func(_ context.Context, service, version string) ([]string, error) {
		if service != address.ServiceName || version != address.ServiceVersion {
			t.Errorf("wrong HTTP target %s@%s", service, version)
		}
		return []string{upstream.URL}, nil
	}))
	defer proxy.Close()
	rpc := invokeFunc(func(_ context.Context, resolved route.ResolvedRoute, _ []any) (any, error) {
		if resolved.ServiceName != user.ServiceName || resolved.ServiceVersion != user.ServiceVersion || resolved.Route.Backend.Dubbo.DubboVersion != "original-rpc" {
			t.Error("wrong RPC target", resolved)
		}
		return "user", nil
	})
	authenticator := auth.New(sessionFinder(func(_ context.Context, sid string) (*auth.Session, error) {
		id := int64(43)
		if sid == "canary" {
			id = 42
		}
		return &auth.Session{SessionID: sid, UserID: id, Role: "USER"}, nil
	}))
	router := route.NewRouter()
	router.SetCompiler(NewRegistry(false, nil, rpc, proxy).Compile)
	handler := NewGatewayRoutingHandler(router, authenticator)
	synchronizer, err := route.StartSynchronizer(context.Background(), source, router, "catalog.json", "traffic.json", slog.Default())
	if err != nil {
		t.Fatal(err)
	}
	defer synchronizer.Close()

	assertResponse := func(t *testing.T, path, sid string, code int, body string) {
		t.Helper()
		req := httptest.NewRequest("GET", path, nil)
		if sid != "" {
			req.AddCookie(&http.Cookie{Name: "sessionId", Value: sid})
		}
		out := httptest.NewRecorder()
		handler.ServeHTTP(out, req)
		if out.Code != code || out.Body.String() != body {
			t.Fatalf("%s cookie %q: got %d %q, want %d %q", path, sid, out.Code, out.Body.String(), code, body)
		}
	}
	canary := route.RouteOverride{HTTPMethod: "GET", Path: path, DefaultTarget: user, Canary: &route.RouteCanary{Target: address, UserIDs: []string{"42"}}}
	cutover := route.RouteOverride{HTTPMethod: "GET", Path: path, DefaultTarget: address}
	for _, phase := range []struct {
		name                string
		overrides           []route.RouteOverride
		wantDefault, want42 string
	}{
		{"registered", nil, "user", "user"},
		{"allowlist", []route.RouteOverride{canary}, "user", "address"},
		{"cutover", []route.RouteOverride{cutover}, "address", "address"},
		{"rollback", nil, "user", "user"},
	} {
		t.Run(phase.name, func(t *testing.T) {
			traffic.RouteOverrides = phase.overrides
			source.set("traffic.json", canaryJSON(t, traffic))
			deadline := time.Now().Add(3 * time.Second)
			for {
				selector, found := router.Match("GET", path)
				if found {
					defaultRoute, ok := selector.Select(0)
					user42Route, ok42 := selector.Select(42)
					if ok && ok42 && defaultRoute.ServiceName == phase.wantDefault && user42Route.ServiceName == phase.want42 {
						break
					}
				}
				if time.Now().After(deadline) {
					t.Fatal("traffic update did not reach router")
				}
				time.Sleep(time.Millisecond)
			}
			bodies := map[string]string{"user": `"user"`, "address": "address"}
			assertResponse(t, path, "", 200, bodies[phase.wantDefault])
			assertResponse(t, path, "other", 200, bodies[phase.wantDefault])
			assertResponse(t, path, "canary", 200, bodies[phase.want42])
			assertResponse(t, profile.Path, "canary", 200, bodies["user"])
			assertResponse(t, unpublished.Path, "canary", 404, "")
		})
	}
}
