package httpapi

import (
	"context"
	"encoding/json"
	"errors"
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

func canaryJSON(t *testing.T, value any) string {
	t.Helper()
	data, err := json.Marshal(value)
	if err != nil {
		t.Fatal(err)
	}
	return string(data)
}

func demoTraffic(canary *route.CanaryRule, defaultVersion string) route.Traffic {
	return route.Traffic{SchemaVersion: 1, Services: map[string]route.ServiceTrafficPolicy{
		"demo": {DefaultVersion: defaultVersion, Canary: canary},
	}}
}

func demoRoute(access route.Access) route.Route {
	return route.Route{Path: "/api/demo/run", HTTPMethod: "POST", Access: access, Backend: route.Backend{Type: "dubbo", Dubbo: &route.DubboBackend{InterfaceName: "example.Demo", MethodName: "run", ParameterTypes: []string{"example.Request"}}}, Behavior: route.DefaultBehavior()}
}

func newCanaryRoutes(t *testing.T, stable, next route.Route, canary *route.CanaryRule, rpcClient RPCInvoker) (*route.Router, *routingConfigSource) {
	t.Helper()
	stable, next = route.CloneRoute(stable), route.CloneRoute(next)
	stable.Backend.Dubbo.DubboVersion, next.Backend.Dubbo.DubboVersion = "1.0", "1.1"
	stable.Backend.Dubbo.ParameterTypes, next.Backend.Dubbo.ParameterTypes = []string{"example.RequestV1"}, []string{"example.RequestV2"}
	source := &routingConfigSource{values: map[string]string{
		"catalog.json":                canaryJSON(t, route.Catalog{SchemaVersion: 2, DataIDs: []string{"demo-gateway-api-1.0.0.json", "demo-gateway-api-2.0.0.json"}}),
		"traffic.json":                canaryJSON(t, demoTraffic(canary, "1.0.0")),
		"demo-gateway-api-1.0.0.json": canaryJSON(t, route.Manifest{SchemaVersion: 3, ServiceName: "demo", ServiceVersion: "1.0.0", Routes: []route.Route{stable}}),
		"demo-gateway-api-2.0.0.json": canaryJSON(t, route.Manifest{SchemaVersion: 3, ServiceName: "demo", ServiceVersion: "2.0.0", Routes: []route.Route{next}}),
	}, listeners: make(map[string]func())}
	router := route.NewRouter()
	registry := NewRegistry(false, nil, rpcClient, nil)
	router.SetCompiler(registry.Compile)
	synchronizer, err := route.StartSynchronizer(context.Background(), source, router, "catalog.json", "traffic.json", slog.New(slog.NewTextHandler(io.Discard, nil)))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(synchronizer.Close)
	return router, source
}

func demoRequest(cookie string) *http.Request {
	r := httptest.NewRequest("POST", "/api/demo/run", strings.NewReader(`{"value":"hello","userId":"9007199254740993"}`))
	r.Header.Set("Content-Type", "application/json")
	r.Header.Set("Cookie", cookie)
	// 这些不可信字段不参与选版。
	r.Header.Set("x-gbm-user-id", "9007199254740993")
	r.Header.Set("x-gbm-role", "ADMIN")
	r.Header.Set("X-Service-Version", "2.0.0")
	return r
}

func TestCanaryIdentityAndSelectedVersionAuthorization(t *testing.T) {
	const largeID int64 = 9007199254740993
	allowlisted := &route.CanaryRule{Version: "2.0.0", UserIDs: []string{"9007199254740993"}, Percentage: 0}
	all := &route.CanaryRule{Version: "2.0.0", UserIDs: []string{}, Percentage: 100}
	for _, tc := range []struct {
		name            string
		rule            *route.CanaryRule
		stable, next    route.Access
		cookie, role    string
		expired, broken bool
		status, reads   int
		version         string
	}{
		{"no-rule-public", nil, route.Public, route.Login, "sessionId=a; sessionId=b", "USER", false, false, 200, 0, "1.0.0"},
		{"zero-empty-rule", &route.CanaryRule{Version: "2.0.0", UserIDs: []string{}}, route.Public, route.Login, "sessionId=sid", "USER", false, true, 200, 0, "1.0.0"},
		{"anonymous-ignores-forgery", all, route.Public, route.Login, "", "", false, false, 200, 0, "1.0.0"},
		{"expired-session", all, route.Public, route.Login, "sessionId=sid", "USER", true, false, 200, 1, "1.0.0"},
		{"expired-login", all, route.Login, route.Public, "sessionId=sid", "USER", true, false, 401, 1, ""},
		{"banned-as-anonymous", allowlisted, route.Public, route.Login, "sessionId=banned", "", false, false, 200, 1, "1.0.0"},
		{"banned-login-rejected-after-selection", allowlisted, route.Login, route.Public, "sessionId=banned", "", false, false, 403, 1, ""},
		{"allowlist-single-read", allowlisted, route.Admin, route.Login, "sessionId=sid", "USER", false, false, 200, 1, "2.0.0"},
		{"percentage-single-read", all, route.Public, route.Login, "sessionId=sid", "USER", false, false, 200, 1, "2.0.0"},
		{"gray-does-not-grant-admin", allowlisted, route.Public, route.Admin, "sessionId=sid", "USER", false, false, 403, 1, ""},
		{"admin-allowed", allowlisted, route.Public, route.Admin, "sessionId=sid", "ADMIN", false, false, 200, 1, "2.0.0"},
		{"public-does-not-forward-identity", all, route.Login, route.Public, "sessionId=sid", "USER", false, false, 200, 1, "2.0.0"},
		{"redis-error-is-not-anonymous", all, route.Public, route.Public, "sessionId=sid", "USER", false, true, 503, 1, ""},
		{"invalid-role", all, route.Public, route.Public, "sessionId=sid", "ROOT", false, false, 503, 1, ""},
		{"duplicate-cookie", all, route.Public, route.Public, "sessionId=a; sessionId=b", "USER", false, false, 400, 0, ""},
	} {
		t.Run(tc.name, func(t *testing.T) {
			reads, calls := 0, 0
			authenticator := auth.New(sessionFinder(func(_ context.Context, sessionID string) (*auth.Session, error) {
				reads++
				if sessionID == "banned" {
					return nil, auth.ErrAccountBanned
				}
				if tc.broken {
					return nil, errors.New("SECRET redis failure")
				}
				if tc.expired {
					return nil, nil
				}
				return &auth.Session{SessionID: "sid", UserID: largeID, Role: tc.role}, nil
			}))
			rpcClient := invokeWithIdentityFunc(func(_ context.Context, resolvedRoute route.ResolvedRoute, args []any, session *auth.Session, cookieSessionID, refreshToken string) (any, error) {
				calls++
				if resolvedRoute.ServiceVersion != tc.version {
					t.Error("wrong version", resolvedRoute)
				}
				wantDubboVersion, wantType := "1.0", "example.RequestV1"
				if tc.version == "2.0.0" {
					wantDubboVersion, wantType = "1.1", "example.RequestV2"
				}
				if resolvedRoute.Route.Backend.Dubbo.DubboVersion != wantDubboVersion ||
					resolvedRoute.Route.Backend.Dubbo.ParameterTypes[0] != wantType || len(args) != 1 || args[0].(map[string]any)["value"] != "hello" {
					t.Error("mixed request contract", resolvedRoute, args)
				}

				if resolvedRoute.Route.Access == route.Public {
					if session != nil || cookieSessionID != "" || refreshToken != "" {
						t.Error("PUBLIC forwarded gray identity", session)
					}
				} else if session == nil || session.UserID != largeID || session.Role != tc.role {
					t.Error("trusted identity lost", session)
				}
				return map[string]string{"version": resolvedRoute.ServiceVersion}, nil
			})
			router, _ := newCanaryRoutes(t, demoRoute(tc.stable), demoRoute(tc.next), tc.rule, rpcClient)
			response := httptest.NewRecorder()
			NewGatewayRoutingHandler(router, authenticator).ServeHTTP(response, demoRequest(tc.cookie))
			if response.Code != tc.status || reads != tc.reads || (calls == 1) != (tc.status == 200) {
				t.Fatalf("status=%d reads=%d calls=%d body=%s", response.Code, reads, calls, response.Body.String())
			}
			if strings.Contains(response.Body.String(), "SECRET") {
				t.Fatal("identity error leaked")
			}
			if tc.rule != nil && (tc.rule.Percentage > 0 || len(tc.rule.UserIDs) > 0) {
				if !strings.Contains(response.Header().Get("Cache-Control"), "no-store") || response.Header().Get("Vary") != "Cookie" {
					t.Fatal("gray response can be cached across users")
				}
			}
		})
	}
}

func TestCanaryMissingRouteAndUnknownPath(t *testing.T) {
	stable, next := demoRoute(route.Public), demoRoute(route.Login)
	next.Path = "/api/demo/new-only"
	reads := 0
	authenticator := auth.New(sessionFinder(func(context.Context, string) (*auth.Session, error) {
		reads++
		return &auth.Session{SessionID: "sid", UserID: 1, Role: "USER"}, nil
	}))
	rpcClient := invokeFunc(func(context.Context, route.ResolvedRoute, []any) (any, error) {
		t.Fatal("missing route invoked RPC")
		return nil, nil
	})
	router, _ := newCanaryRoutes(t, stable, next, &route.CanaryRule{Version: "2.0.0", UserIDs: []string{}, Percentage: 100}, rpcClient)
	h := NewGatewayRoutingHandler(router, authenticator)

	response := httptest.NewRecorder()
	h.ServeHTTP(response, demoRequest("sessionId=sid"))
	if response.Code != 404 || reads != 1 || response.Body.Len() != 0 || !strings.Contains(response.Header().Get("Cache-Control"), "no-store") {
		t.Fatal("missing canary endpoint fell back", response.Code)
	}
	unknown := demoRequest("sessionId=sid")
	unknown.URL.Path = "/api/unknown"
	response = httptest.NewRecorder()
	h.ServeHTTP(response, unknown)
	if response.Code != 404 || reads != 1 {
		t.Fatal("unknown path performed identity query")
	}
}

func TestCanaryIdentityFailureKeepsAlipayResponseFormat(t *testing.T) {
	r := demoRoute(route.Public)
	r.Backend.Dubbo.InterfaceName, r.Backend.Dubbo.MethodName = "com.github.chenzm77.payment.api.IPaymentService", "handleAlipayNotify"
	r.Behavior = alipayBehavior()
	router, _ := newCanaryRoutes(t, r, r, &route.CanaryRule{Version: "2.0.0", UserIDs: []string{}, Percentage: 100}, nil)
	h := NewGatewayRoutingHandler(router, auth.New(sessionFinder(func(context.Context, string) (*auth.Session, error) { return nil, errors.New("SECRET") })))
	response := httptest.NewRecorder()
	h.ServeHTTP(response, demoRequest("sessionId=sid"))
	if response.Code != 503 || response.Body.String() != "failure" || !strings.HasPrefix(response.Header().Get("Content-Type"), "text/plain") {
		t.Fatalf("wrong callback error: %d %s", response.Code, response.Body.String())
	}
}

func TestTrafficUpdateDuringIdentityLookupKeepsPinnedRuleAndContract(t *testing.T) {
	started, release, finished := make(chan struct{}), make(chan struct{}), make(chan struct{})
	var releaseOnce sync.Once
	unblock := func() { releaseOnce.Do(func() { close(release) }) }
	defer unblock()
	var reads atomic.Int32
	authenticator := auth.New(sessionFinder(func(context.Context, string) (*auth.Session, error) {
		reads.Add(1)
		close(started)
		<-release
		return &auth.Session{SessionID: "sid", UserID: 1, Role: "USER"}, nil
	}))
	rpcClient := invokeFunc(func(_ context.Context, resolvedRoute route.ResolvedRoute, _ []any) (any, error) {
		return map[string]string{"version": resolvedRoute.ServiceVersion}, nil
	})
	router, source := newCanaryRoutes(t, demoRoute(route.Public), demoRoute(route.Login), &route.CanaryRule{Version: "2.0.0", UserIDs: []string{"1"}}, rpcClient)
	h := NewGatewayRoutingHandler(router, authenticator)

	first := httptest.NewRecorder()
	go func() { defer close(finished); h.ServeHTTP(first, demoRequest("sessionId=sid")) }()
	select {
	case <-started:
	case <-time.After(3 * time.Second):
		t.Fatal("identity query did not start")
	}
	// 在 Redis 查询期间撤回灰度，新的请求应立即使用默认版本。
	source.set("traffic.json", canaryJSON(t, demoTraffic(nil, "1.0.0")))
	deadline := time.Now().Add(3 * time.Second)
	for {
		selector, _ := router.Match("POST", "/api/demo/run")
		if !selector.NeedsIdentity() {
			break
		}
		if time.Now().After(deadline) {
			t.Fatal("withdrawal not loaded")
		}
		time.Sleep(time.Millisecond)
	}
	second := httptest.NewRecorder()
	h.ServeHTTP(second, demoRequest("sessionId=sid"))
	if second.Code != 200 || !strings.Contains(second.Body.String(), `"version":"1.0.0"`) {
		t.Fatal("new request did not see withdrawal")
	}
	unblock()
	select {
	case <-finished:
	case <-time.After(3 * time.Second):
		t.Fatal("inflight request did not finish")
	}
	if first.Code != 200 || !strings.Contains(first.Body.String(), `"version":"2.0.0"`) || reads.Load() != 1 {
		t.Fatalf("request mixed snapshots or read twice: %d %s, reads=%d", first.Code, first.Body.String(), reads.Load())
	}
}
