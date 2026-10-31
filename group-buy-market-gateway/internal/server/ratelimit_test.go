package server

import (
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"testing"
	"time"

	"dubbo.apache.org/dubbo-go/v3/common/constant"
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

func limitedRoute(method string) route.Entry {
	entry := route.Entry{Route: route.Route{
		Path: "/api/auth/verify-code", HTTPMethod: "POST", Access: route.Public,
		InterfaceName: authInterface, MethodName: method, ParameterTypes: []string{"example.Request"},
	}}
	if method == "createOrder" {
		entry.Route.Path, entry.Route.Access = "/api/orders/create", route.Login
		entry.Route.InterfaceName = "com.github.chenzm77.order.api.IOrderService"
	}
	return entry
}

func TestSMSRateLimitBeforeRPCAndAliasesShareQuota(t *testing.T) {
	s, limits := httpLimits(t)
	calls := 0
	invoker := invokeFunc(func(_ context.Context, _ route.Entry, arguments []any) (any, error) {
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
		entry := limitedRoute("sendVerifyCode")
		entry.Route.Path = test.path
		request := jsonRequest("POST", test.path, `{"phone":"`+test.phone+`"}`)
		response := httptest.NewRecorder()
		NewHandler(oneRoute{entry}, invoker, nil, limits).ServeHTTP(response, request)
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
	entry := limitedRoute("sendVerifyCode")
	response := httptest.NewRecorder()
	NewHandler(oneRoute{entry}, invoker, nil, limits).ServeHTTP(response, jsonRequest("POST", entry.Route.Path, `{"phone":"13800000000"}`))
	if response.Code != 200 || calls != 3 {
		t.Fatal("expired cooldown did not recover")
	}
}

func TestOrderUsesTrustedUserNotBodyHeaderOrSessionID(t *testing.T) {
	_, limits := httpLimits(t)
	entry := limitedRoute("createOrder")
	reads, calls := 0, 0
	identities := auth.New(sessionFinder(func(_ context.Context, id string) (*auth.Session, error) {
		reads++
		userID := int64(9007199254740993)
		if id == "different-user" {
			userID++
		}
		return &auth.Session{SessionID: id, UserID: userID, Role: "USER"}, nil
	}))
	handler := NewHandler(oneRoute{entry}, invokeFunc(func(ctx context.Context, _ route.Entry, _ []any) (any, error) {
		calls++
		fields := ctx.Value(constant.AttachmentKey).(map[string]any)
		if fields["x-gbm-user-id"] == "666" {
			t.Fatal("forged identity reached RPC")
		}
		return nil, nil
	}), identities, limits)
	for i, sessionID := range []string{"session-a", "session-a", "session-b", "session-c", "different-user"} {
		request := jsonRequest("POST", entry.Route.Path, `{"userId":`+strconv.Itoa(i+1)+`}`)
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
	s, limits := httpLimits(t)
	identities := auth.New(sessionFinder(func(_ context.Context, id string) (*auth.Session, error) {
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
		entry := limitedRoute(test.method)
		request := jsonRequest("POST", entry.Route.Path, test.body)
		if test.cookie != "" {
			request.AddCookie(&http.Cookie{Name: "sessionId", Value: test.cookie})
		}
		response := httptest.NewRecorder()
		NewHandler(oneRoute{entry}, nil, identities, limits).ServeHTTP(response, request)
		if response.Code != test.status || len(s.Keys()) != 0 {
			t.Fatalf("status=%d keys=%v body=%s", response.Code, s.Keys(), response.Body.String())
		}
	}
}

func TestLimitStoreFailureIs503AndRPCFailureDoesNotRefund(t *testing.T) {
	s, limits := httpLimits(t)
	entry := limitedRoute("sendVerifyCode")
	calls := 0
	handler := NewHandler(oneRoute{entry}, invokeFunc(func(context.Context, route.Entry, []any) (any, error) {
		calls++
		return nil, errors.New("downstream unavailable")
	}), nil, limits)
	for _, status := range []int{502, 429} {
		response := httptest.NewRecorder()
		handler.ServeHTTP(response, jsonRequest("POST", entry.Route.Path, `{"phone":"13800000000"}`))
		if response.Code != status {
			t.Fatalf("status=%d body=%s", response.Code, response.Body.String())
		}
	}
	s.SetError("SECRET Redis failure with phone=13800000000")
	response := httptest.NewRecorder()
	handler.ServeHTTP(response, jsonRequest("POST", entry.Route.Path, `{"phone":"13900000000"}`))
	if response.Code != 503 || !strings.Contains(response.Body.String(), "RATE_LIMIT_UNAVAILABLE") ||
		strings.Contains(response.Body.String(), "SECRET") || response.Header().Get("Retry-After") != "" || calls != 1 {
		t.Fatalf("unsafe/unexpected response=%d %s calls=%d", response.Code, response.Body.String(), calls)
	}
	// 没有限流规则的公开接口不会因限流 Redis 故障被拒绝。
	other := publicQuery()
	response = httptest.NewRecorder()
	NewHandler(oneRoute{other}, invokeFunc(func(context.Context, route.Entry, []any) (any, error) { return nil, nil }), nil, limits).
		ServeHTTP(response, httptest.NewRequest("GET", other.Route.Path, nil))
	if response.Code != 200 {
		t.Fatal("unmatched public route was blocked by quota store")
	}
}

func TestLoginRuleAndHTTPAdapterReadyButSpecialRouteStaysClosed(t *testing.T) {
	s, limits := httpLimits(t)
	entry := limitedRoute("login")
	request := jsonRequest("POST", entry.Route.Path, `{"phone":"13800000000","code":"1234"}`)
	response := httptest.NewRecorder()
	NewHandler(oneRoute{entry}, nil, nil, limits).ServeHTTP(response, request)
	if response.Code != 501 || len(s.Keys()) != 0 {
		t.Fatal("closed login route executed or consumed quota")
	}
	// 单独验证已具备的限流阶段；没有为了测试而解除 login 的 Cookie 响应保护。
	ctx := trustedAttachmentContext(context.Background(), nil)
	for i := 0; i < 6; i++ {
		response := httptest.NewRecorder()
		allowed := allowBusinessRequest(response, ctx, entry, []any{map[string]any{"phone": "13800000000"}}, limits)
		if allowed != (i < 5) || (!allowed && (response.Code != 429 || response.Header().Get("Retry-After") != "60")) {
			t.Fatalf("attempt=%d allowed=%v response=%d", i, allowed, response.Code)
		}
	}
}

func TestRetryAfterRoundsUpAndMissingLimiterFailsClosed(t *testing.T) {
	entry := limitedRoute("sendVerifyCode")
	for _, test := range []struct {
		limits *ratelimit.Limiter
		status int
		wait   string
	}{
		{ratelimit.New(quotaFunc(func(context.Context, string, ratelimit.Algorithm, int, time.Duration) (ratelimit.Decision, error) {
			return ratelimit.Decision{RetryAfter: 1001 * time.Millisecond}, nil
		})), 429, "2"},
		{nil, 503, ""},
	} {
		response := httptest.NewRecorder()
		NewHandler(oneRoute{entry}, nil, nil, test.limits).ServeHTTP(response, jsonRequest("POST", entry.Route.Path, `{"phone":"13800000000"}`))
		if response.Code != test.status || response.Header().Get("Retry-After") != test.wait {
			t.Fatalf("status=%d headers=%v", response.Code, response.Header())
		}
	}
}
