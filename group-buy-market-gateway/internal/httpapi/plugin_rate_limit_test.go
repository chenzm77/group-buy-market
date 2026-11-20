package httpapi

import (
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"testing"
	"time"

	"github.com/alicebob/miniredis/v2"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/ratelimit"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
	"github.com/redis/go-redis/v9"
)

type quotaFunc func(context.Context, string, ratelimit.Algorithm, int, time.Duration) (ratelimit.Decision, error)

func (f quotaFunc) Take(ctx context.Context, key string, algorithm ratelimit.Algorithm, n int, window time.Duration) (ratelimit.Decision, error) {
	return f(ctx, key, algorithm, n, window)
}

func httpLimits(t *testing.T) (*miniredis.Miniredis, *ratelimit.Limiter) {
	t.Helper()
	s := miniredis.RunT(t)
	s.SetTime(time.Unix(1700000000, 0))
	client := redis.NewClient(&redis.Options{Addr: s.Addr(), Protocol: 2, MaxRetries: -1, ContextTimeoutEnabled: true})
	t.Cleanup(func() { _ = client.Close() })
	return s, ratelimit.New(ratelimit.NewRedisStore(client))
}

func limitedRoute(method string) route.ResolvedRoute {
	resolvedRoute := route.ResolvedRoute{Route: route.Route{
		Path: "/api/auth/verify-code", HTTPMethod: "POST", Access: route.Public, Backend: route.Backend{Type: "dubbo", Dubbo: &route.DubboBackend{InterfaceName: authInterface, MethodName: method, ParameterTypes: []string{"example.Request"}}}, Behavior: route.DefaultBehavior(),
	}}
	if method == "createOrder" {
		resolvedRoute.Route.Path, resolvedRoute.Route.Access = "/api/orders/create", route.Login
		resolvedRoute.Route.Backend.Dubbo.InterfaceName = "com.github.chenzm77.order.api.v1_0_0.IOrderService"
	}
	resolvedRoute.Route.Behavior = authBehavior(method)
	return resolvedRoute
}

func TestSMSRateLimitBeforeRPCAndAliasesShareQuota(t *testing.T) {
	s, limiter := httpLimits(t)
	calls := 0
	rpcClient := invokeFunc(func(_ context.Context, _ route.ResolvedRoute, arguments []any) (any, error) {
		calls++
		if arguments[0].(map[string]any)["phone"] == nil {
			t.Fatal("rate limiting consumed or changed the request Body")
		}
		return nil, nil
	})
	for _, test := range []struct {
		path, phone string
		status      int
	}{
		{"/api/auth/verify-code", "13800000000", 200},
		{"/api/auth/verify-code", "13800000000", 429},
		{"/api/sms-alias", "13800000000", 429},
		{"/api/auth/verify-code", "13900000000", 200},
	} {
		resolvedRoute := limitedRoute("sendVerifyCode")
		resolvedRoute.Route.Path = test.path
		request := jsonRequest("POST", test.path, `{"phone":"`+test.phone+`"}`)
		response := httptest.NewRecorder()
		newSingleRouteHandler(t, resolvedRoute, nil, NewRegistry(false, limiter, rpcClient, nil)).ServeHTTP(response, request)
		if response.Code != test.status {
			t.Fatalf("status=%d body=%s", response.Code, response.Body.String())
		}
		if test.status == 429 && (response.Header().Get("Retry-After") != "60" || !strings.Contains(response.Body.String(), "BUSINESS_RATE_LIMITED")) {
			t.Fatalf("invalid rate limit response: %v %s", response.Header(), response.Body.String())
		}
	}
	if calls != 2 {
		t.Fatalf("limited requests reached RPC: calls=%d", calls)
	}
	s.FastForward(time.Minute)
	resolvedRoute := limitedRoute("sendVerifyCode")
	response := httptest.NewRecorder()
	newSingleRouteHandler(t, resolvedRoute, nil, NewRegistry(false, limiter, rpcClient, nil)).ServeHTTP(response, jsonRequest("POST", resolvedRoute.Route.Path, `{"phone":"13800000000"}`))
	if response.Code != 200 || calls != 3 {
		t.Fatal("expired cooldown did not recover")
	}
}

func TestOrderUsesTrustedUserNotBodyHeaderOrSessionID(t *testing.T) {
	_, limiter := httpLimits(t)
	resolvedRoute := limitedRoute("createOrder")
	reads, calls := 0, 0
	authenticator := auth.New(sessionFinder(func(_ context.Context, id string) (*auth.Session, error) {
		reads++
		userID := int64(9007199254740993)
		if id == "different-user" {
			userID++
		}
		return &auth.Session{SessionID: id, UserID: userID, Role: "USER"}, nil
	}))
	handler := newSingleRouteHandler(t, resolvedRoute, authenticator, NewRegistry(false, limiter, invokeWithIdentityFunc(func(_ context.Context, _ route.ResolvedRoute, _ []any, session *auth.Session, cookieSessionID, refreshToken string) (any, error) {
		calls++

		if session == nil || session.UserID == 666 {
			t.Fatal("forged identity reached RPC")
		}
		return nil, nil
	}), nil))

	for i, sessionID := range []string{"session-a", "session-a", "session-b", "session-c", "different-user"} {
		request := jsonRequest("POST", resolvedRoute.Route.Path, `{"userId":`+strconv.Itoa(i+1)+`}`)
		request.AddCookie(&http.Cookie{Name: "sessionId", Value: sessionID})
		request.Header.Set("x-gbm-user-id", "666")
		response := httptest.NewRecorder()
		handler.ServeHTTP(response, request)
		want := 200
		if i == 3 {
			want = 429
		}
		if response.Code != want {
			t.Fatalf("request=%d status=%d body=%s", i, response.Code, response.Body.String())
		}
	}
	if reads != 5 || calls != 4 {
		t.Fatalf("repeated Session lookup or wrong quota: reads=%d calls=%d", reads, calls)
	}
}

func TestInvalidRequestsAndDeniedIdentityDoNotConsumeQuota(t *testing.T) {
	s, limiter := httpLimits(t)
	authenticator := auth.New(sessionFinder(func(_ context.Context, id string) (*auth.Session, error) {
		return &auth.Session{SessionID: id, UserID: 1, Role: "USER"}, nil
	}))
	for _, test := range []struct {
		method, body, cookie string
		status               int
	}{
		{"sendVerifyCode", `{}`, "", 400},
		{"sendVerifyCode", `{"phone":13800000000}`, "", 400},
		{"sendVerifyCode", `{"phone":" 13800000000"}`, "", 400},
		{"sendVerifyCode", `{"phone":`, "", 400},
		{"createOrder", `{}`, "", 401},
		{"createOrder", `not json`, "sid", 400},
	} {
		resolvedRoute := limitedRoute(test.method)
		request := jsonRequest("POST", resolvedRoute.Route.Path, test.body)
		if test.cookie != "" {
			request.AddCookie(&http.Cookie{Name: "sessionId", Value: test.cookie})
		}
		response := httptest.NewRecorder()
		newSingleRouteHandler(t, resolvedRoute, authenticator, NewRegistry(false, limiter, nil, nil)).ServeHTTP(response, request)
		if response.Code != test.status || len(s.Keys()) != 0 {
			t.Fatalf("status=%d keys=%v body=%s", response.Code, s.Keys(), response.Body.String())
		}
	}
}

func TestLimitStoreFailureIs503AndRPCFailureDoesNotRefund(t *testing.T) {
	s, limiter := httpLimits(t)
	resolvedRoute := limitedRoute("sendVerifyCode")
	calls := 0
	handler := newSingleRouteHandler(t, resolvedRoute, nil, NewRegistry(false, limiter, invokeFunc(func(context.Context, route.ResolvedRoute, []any) (any, error) {
		calls++
		return nil, errors.New("downstream unavailable")
	}), nil))

	for _, status := range []int{502, 429} {
		response := httptest.NewRecorder()
		handler.ServeHTTP(response, jsonRequest("POST", resolvedRoute.Route.Path, `{"phone":"13800000000"}`))
		if response.Code != status {
			t.Fatalf("status=%d body=%s", response.Code, response.Body.String())
		}
	}
	s.SetError("SECRET Redis failure with phone=13800000000")
	response := httptest.NewRecorder()
	handler.ServeHTTP(response, jsonRequest("POST", resolvedRoute.Route.Path, `{"phone":"13900000000"}`))
	if response.Code != 503 || !strings.Contains(response.Body.String(), "RATE_LIMIT_UNAVAILABLE") ||
		strings.Contains(response.Body.String(), "SECRET") || response.Header().Get("Retry-After") != "" || calls != 1 {
		t.Fatalf("unsafe/unexpected response=%d %s calls=%d", response.Code, response.Body.String(), calls)
	}
	// 没有限流规则的公开接口不会因限流 Redis 故障被拒绝。
	other := publicQuery()
	response = httptest.NewRecorder()
	newSingleRouteHandler(t, other, nil, NewRegistry(false, limiter, invokeFunc(func(context.Context, route.ResolvedRoute, []any) (any, error) { return nil, nil }), nil)).
		ServeHTTP(response, httptest.NewRequest("GET", other.Route.Path, nil))
	if response.Code != 200 {
		t.Fatal("unmatched public route was blocked by quota store")
	}
}

func TestLoginEntersExistingRateLimitBeforeRPC(t *testing.T) {
	s, limiter := httpLimits(t)
	resolvedRoute := limitedRoute("login")
	calls := 0
	handler := newSingleRouteHandler(t, resolvedRoute, nil, NewRegistry(false, limiter, invokeFunc(func(context.Context, route.ResolvedRoute, []any) (any, error) {
		calls++
		return authTokenResult(), nil
	}), nil))

	for i := 0; i < 6; i++ {
		response := httptest.NewRecorder()
		handler.ServeHTTP(response, jsonRequest("POST", resolvedRoute.Route.Path, `{"phone":"13800000000","code":"1234"}`))
		status := 200
		if i == 5 {
			status = 429
		}
		if response.Code != status || (i == 5 && (response.Header().Get("Retry-After") != "60" || len(response.Result().Cookies()) != 0)) {
			t.Fatalf("attempt=%d response=%d %s", i, response.Code, response.Body.String())
		}
	}
	if calls != 5 || len(s.Keys()) == 0 {
		t.Fatalf("calls=%d keys=%v", calls, s.Keys())
	}
}

func TestRetryAfterRoundsUpAndMissingLimiterFailsClosed(t *testing.T) {
	resolvedRoute := limitedRoute("sendVerifyCode")
	for _, test := range []struct {
		limiter *ratelimit.Limiter
		status  int
		wait    string
	}{
		{ratelimit.New(quotaFunc(func(context.Context, string, ratelimit.Algorithm, int, time.Duration) (ratelimit.Decision, error) {
			return ratelimit.Decision{RetryAfter: 1001 * time.Millisecond}, nil
		})), 429, "2"},
		{nil, 503, ""},
	} {
		response := httptest.NewRecorder()
		newSingleRouteHandler(t, resolvedRoute, nil, NewRegistry(false, test.limiter, nil, nil)).ServeHTTP(response, jsonRequest("POST", resolvedRoute.Route.Path, `{"phone":"13800000000"}`))
		if response.Code != test.status || response.Header().Get("Retry-After") != test.wait {
			t.Fatalf("status=%d headers=%v", response.Code, response.Header())
		}
	}
}
