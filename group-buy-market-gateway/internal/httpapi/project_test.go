package httpapi

import (
	"bufio"
	"context"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/ratelimit"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
	"github.com/gorilla/websocket"
)

// 读取实际示例，替代 Nacos 存储与业务上游。代理、网络、选版、身份和配置编译均走真实路径。
func exampleGateway(t *testing.T, project string, upstream string) *httptest.Server {
	t.Helper()
	root := filepath.Join("../../examples", project)
	bootstrap, err := config.LoadBootstrap(filepath.Join(root, "bootstrap.yaml"))
	if err != nil {
		t.Fatal(err)
	}
	source := &routingConfigSource{values: map[string]string{}, listeners: map[string]func(){}}
	files, err := os.ReadDir(filepath.Join(root, "nacos"))
	if err != nil {
		t.Fatal(err)
	}
	for _, file := range files {
		b, err := os.ReadFile(filepath.Join(root, "nacos", file.Name()))
		if err != nil {
			t.Fatal(err)
		}
		source.values[file.Name()] = string(b)
	}
	t.Setenv("UPSTREAM_URL", upstream)
	cfg, err := config.Load(source, bootstrap.Imports)
	if err != nil {
		t.Fatal(err)
	}
	if cfg.Redis.Host != "" || cfg.Dubbo.ApplicationName != "" {
		t.Fatal("HTTP-only deployment unexpectedly needs middleware")
	}
	p, err := ProjectProvider(cfg.Authentication, nil)
	if err != nil {
		t.Fatal(err)
	}
	endpoints, err := NewUpstreams(cfg.HTTPUpstreams, nil)
	if err != nil {
		t.Fatal(err)
	}
	proxy := NewHTTPProxy(endpoints)
	registry := NewRegistry(false, nil, nil, proxy)
	router := route.NewRouter()
	router.SetCompiler(registry.ProjectCompiler(cfg))
	syncer, err := route.StartSynchronizer(context.Background(), source, router, bootstrap.CatalogDataID, bootstrap.TrafficDataID, slog.Default())
	if err != nil {
		t.Fatal(err)
	}
	server := httptest.NewServer(NewGatewayRoutingHandler(router, p))
	t.Cleanup(func() { proxy.Close(); server.Close(); syncer.Close() })
	return server
}

func TestAgentExampleAuthStreamAndCookieIsolation(t *testing.T) {
	token := strings.Repeat("a", 40)
	t.Setenv("AGENT_API_KEY", token)
	finish := make(chan struct{})
	up := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		body, _ := io.ReadAll(r.Body)
		if r.URL.RequestURI() != "/chat/stream?q=1" || string(body) != "question" || r.Header.Get("X-Gbm-User-Id") != "42" ||
			r.Header.Get("Cookie") != "sessionId=own" || r.Header.Get("X-API-Key") != "" || r.Header.Get("X-Gbm-Role") != "USER" {
			t.Error("upstream saw wrong path, identity, body or credentials")
		}
		w.Header().Set("Content-Type", "text/event-stream")
		w.Header().Add("Set-Cookie", "refreshToken=own; HttpOnly")
		io.WriteString(w, "data: first\n\n")
		w.(http.Flusher).Flush()
		select {
		case <-finish:
		case <-r.Context().Done():
		}
	}))
	defer up.Close()
	defer close(finish)
	server := exampleGateway(t, "agent", up.URL)
	client := &http.Client{Timeout: 3 * time.Second}
	for _, tc := range []struct {
		host, key string
		status    int
	}{{"wrong.example", token, 404}, {"agent.example", "", 401}, {"agent.example", "wrong", 401}, {"agent.example", token, 200}} {
		req, _ := http.NewRequest("POST", server.URL+"/v1/chat/completions?q=1", strings.NewReader("question"))
		req.Host = tc.host
		req.Header.Set("Cookie", "sessionId=own")
		req.Header.Set("X-Gbm-Role", "ADMIN")
		if tc.key != "" {
			req.Header.Set("X-Api-Key", tc.key)
		}
		resp, err := client.Do(req)
		if err != nil {
			t.Fatal(err)
		}
		if resp.StatusCode != tc.status {
			resp.Body.Close()
			t.Fatalf("status %d want %d", resp.StatusCode, tc.status)
		}
		if tc.status == 200 {
			line, err := bufio.NewReader(resp.Body).ReadString('\n')
			if err != nil || line != "data: first\n" || resp.Header.Get("Set-Cookie") != "refreshToken=own; HttpOnly" {
				t.Error("SSE buffered or cookie lost", line, err)
			}
		}
		resp.Body.Close()
	}
}

func TestLiveExampleWebSocket(t *testing.T) {
	up := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/ws/198" || r.Header.Get("X-Gbm-User-Id") != "" || r.Header.Get("Cookie") != "sessionId=live" {
			t.Error("wrong room or auth metadata")
		}
		var upgrade websocket.Upgrader
		c, err := upgrade.Upgrade(w, r, nil)
		if err != nil {
			t.Error(err)
			return
		}
		defer c.Close()
		kind, data, err := c.ReadMessage()
		if err == nil {
			err = c.WriteMessage(kind, data)
		}
		if err != nil {
			t.Error(err)
		}
	}))
	defer up.Close()
	server := exampleGateway(t, "live", up.URL)
	dial := websocket.Dialer{HandshakeTimeout: 3 * time.Second}
	c, _, err := dial.Dial("ws"+strings.TrimPrefix(server.URL, "http")+"/rooms/198/ws", http.Header{"Host": {"live.example"}, "X-Gbm-User-Id": {"200"}, "Cookie": {"sessionId=live"}})
	if err != nil {
		t.Fatal(err)
	}
	defer c.Close()
	_ = c.SetReadDeadline(time.Now().Add(3 * time.Second))
	if err = c.WriteMessage(websocket.TextMessage, []byte("hello")); err != nil {
		t.Fatal(err)
	}
	_, data, err := c.ReadMessage()
	if err != nil || string(data) != "hello" {
		t.Fatal(err, string(data))
	}
}

func TestProjectRejectsUnavailableFeatures(t *testing.T) {
	reg := NewRegistry(false, nil, nil, nil)
	cfg := config.Config{Authentication: config.Authentication{Provider: "none"}}
	compile := reg.ProjectCompiler(cfg)
	if _, err := compile(limitedRoute("login")); err == nil {
		t.Fatal("Dubbo must require an explicit dependency")
	}
	limited := httpRoute("request")
	limited.Route.Behavior.BeforeInvoke = []route.Component{component("rate-limit.v1", `{"name":"api","subject":"ip","algorithm":"cooldown","windowMs":5000,"limit":1}`)}
	if _, err := compile(limited); err == nil || !strings.Contains(err.Error(), "Redis") {
		t.Fatal(err)
	}
	limited.Route.Access = route.Login
	if _, err := compile(limited); err == nil || !strings.Contains(err.Error(), "PUBLIC") {
		t.Fatal(err)
	}
	for _, cfg := range []config.Authentication{{Provider: "unknown"}, {Provider: "api-key"}, {Provider: "api-key", APIKeys: map[string]string{"42": "short"}}} {
		if _, err := ProjectProvider(cfg, nil); err == nil {
			t.Error("bad identity settings accepted")
		}
	}
}

func TestProjectRateSubjects(t *testing.T) {
	for _, tc := range []struct{ kind, field string }{{"ip", ""}, {"route", ""}, {"header", "X-Tenant"}, {"query", "team"}, {"cookie", "tenant"}, {"field", "team"}} {
		t.Run(tc.kind, func(t *testing.T) {
			var keys []string
			limiter := ratelimit.NewScoped(quotaFunc(func(_ context.Context, key string, _ ratelimit.Algorithm, _ int, _ time.Duration) (ratelimit.Decision, error) {
				keys = append(keys, key)
				return ratelimit.Decision{Allowed: true}, nil
			}), "live")
			cfg := demoRoute(route.Public)
			plugin, err := rateLimitPluginFactory(limiter)([]byte(`{"name":"api","subject":"`+tc.kind+`","field":"`+tc.field+`","limit":2,"algorithm":"sliding-window","windowMs":10000}`), cfg)
			if err != nil {
				t.Fatal(err)
			}
			for _, v := range []string{"secret1", "secret2"} {
				req := httptest.NewRequest("GET", "/api/demo?team="+v, nil)
				req.Header.Set("Cookie", "tenant="+v)
				req.Header.Set("X-Tenant", v)
				req.Header.Set("X-Forwarded-For", v)
				if fail := plugin(&routeRequest{request: req, resolved: route.ResolvedRoute{Route: cfg}, provider: auth.Anonymous{}, dubboArguments: []any{map[string]any{"team": v}}}); fail != nil {
					t.Fatal(fail)
				}
			}
			same := tc.kind == "ip" || tc.kind == "route"
			if len(keys) != 2 || (keys[0] == keys[1]) != same || strings.Contains(keys[0], "secret") || !strings.HasPrefix(keys[0], "live:gateway:ratelimit:") {
				t.Fatal("incorrect quota partition")
			}
		})
	}
}

func TestStaticVersionAndRegistryAreIsolated(t *testing.T) {
	fixed := map[string]map[string]string{"agent": {"1.0.0": "https://agent.internal:8443"}}
	fallback := resolverFunc(func(_ context.Context, name, version string) ([]string, error) {
		if name != "goods" {
			t.Fatal("static service fell through to discovery")
		}
		return []string{"http://goods.internal"}, nil
	})
	routes, err := NewUpstreams(fixed, fallback)
	if err != nil {
		t.Fatal(err)
	}
	if _, err = routes.Resolve(t.Context(), "agent", "2.0.0"); err == nil {
		t.Fatal("unknown version accepted")
	}
	got, err := routes.Resolve(t.Context(), "goods", "1.0.0")
	if err != nil || len(got) != 1 || got[0] != "http://goods.internal" {
		t.Fatal(got, err)
	}
	for _, bad := range []string{"http://user:password@localhost", "http://localhost/path", "ftp://localhost", "https://host:99999"} {
		if _, err = NewUpstreams(map[string]map[string]string{"agent": {"1.0.0": bad}}, nil); err == nil {
			t.Errorf("invalid URL accepted %s", bad)
		}
	}
}

func TestRateLimitPolicyHotReload(t *testing.T) {
	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { w.WriteHeader(204) }))
	defer upstream.Close()
	upstreams, err := NewUpstreams(map[string]map[string]string{"demo": {"1.0.0": upstream.URL}}, nil)
	if err != nil {
		t.Fatal(err)
	}
	proxy := NewHTTPProxy(upstreams)
	defer proxy.Close()
	_, limiter := httpLimits(t)
	router := route.NewRouter()
	router.SetCompiler(NewRegistry(false, limiter, nil, proxy).Compile)
	item := httpRoute("request").Route
	item.Behavior.BeforeInvoke = []route.Component{component("rate-limit.v1", `{"name":"read","subject":"ip","algorithm":"sliding-window","windowMs":60000,"limit":1}`)}
	traffic := demoTraffic(nil, "1.0.0")
	traffic.SchemaVersion = 2
	source := &routingConfigSource{values: map[string]string{
		"catalog":                     canaryJSON(t, route.Catalog{SchemaVersion: 2, DataIDs: []string{"demo-gateway-api-1.0.0.json"}}),
		"demo-gateway-api-1.0.0.json": canaryJSON(t, route.Manifest{SchemaVersion: 3, ServiceName: "demo", ServiceVersion: "1.0.0", Routes: []route.Route{item}}),
		"traffic":                     canaryJSON(t, traffic),
	}, listeners: map[string]func(){}}
	syncer, err := route.StartSynchronizer(t.Context(), source, router, "catalog", "traffic", slog.Default())
	if err != nil {
		t.Fatal(err)
	}
	defer syncer.Close()
	handler := NewGatewayRoutingHandler(router, auth.Anonymous{})
	check := func(want int) {
		t.Helper()
		w := httptest.NewRecorder()
		handler.ServeHTTP(w, httptest.NewRequest("GET", item.Path, nil))
		if w.Code != want {
			t.Fatalf("status=%d expected %d", w.Code, want)
		}
	}
	check(204)
	check(429)
	traffic.GatewayPolicies = []route.GatewayPolicy{{ServiceName: "demo", Path: item.Path, HTTPMethod: "GET", Rule: "read", Limit: 2, TimeoutMS: 2222}}
	source.set("traffic", canaryJSON(t, traffic))
	deadline := time.Now().Add(2 * time.Second)
	for {
		selector, _ := router.Match("GET", item.Path)
		result, _ := selector.Select(0)
		if result.Route.Backend.HTTP.TimeoutMS == 2222 {
			break
		}
		if time.Now().After(deadline) {
			t.Fatal("policy not installed")
		}
		time.Sleep(time.Millisecond)
	}
	check(204)
	check(429)
}
