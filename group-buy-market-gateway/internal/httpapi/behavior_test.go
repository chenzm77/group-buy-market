package httpapi

import (
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"reflect"
	"testing"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/ratelimit"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// 接入一个代码里原本不存在的接口，只登记处理方案，不修改主链路。
// 各阶段失败都必须使用它的纯文本响应，尤其不能在限流处退回固定 JSON。
func TestNewBehaviorSharesPipelineAndFailureExit(t *testing.T) {
	for _, test := range []struct {
		name   string
		status int
		steps  []string
	}{
		{"identity", 401, nil},
		{"credentials", 400, []string{"identity", "prepare"}},
		{"arguments", 400, []string{"identity", "prepare", "arguments"}},
		{"media-type", 415, []string{"identity", "prepare", "arguments"}},
		{"limited", 429, []string{"identity", "prepare", "arguments", "limit"}},
		{"limit-unavailable", 503, []string{"identity", "prepare", "arguments", "limit"}},
		{"rpc", 502, []string{"identity", "prepare", "arguments", "limit", "rpc"}},
		{"response", 502, []string{"identity", "prepare", "arguments", "limit", "rpc", "success"}},
		{"ok", 200, []string{"identity", "prepare", "arguments", "limit", "rpc", "success"}},
	} {
		t.Run(test.name, func(t *testing.T) {
			var steps []string
			resolvedRoute := publicQuery()
			resolvedRoute.Route.HTTPMethod, resolvedRoute.Route.Access = "POST", route.Login
			resolvedRoute.Route.InterfaceName, resolvedRoute.Route.MethodName = "example.NewCallback", "receive"
			authenticator := auth.New(sessionFinder(func(context.Context, string) (*auth.Session, error) {
				steps = append(steps, "identity")
				return &auth.Session{SessionID: "sid", UserID: 99, Role: "USER"}, nil
			}))
			limiter := ratelimit.New(quotaFunc(func(_ context.Context, key string, _ ratelimit.Algorithm, _ int, _ time.Duration) (ratelimit.Decision, error) {
				steps = append(steps, "limit")
				if key != "gbm:gateway:ratelimit:new-callback:user:99" {
					t.Fatalf("limit did not use typed trusted identity: %s", key)
				}
				if test.name == "limited" {
					return ratelimit.Decision{RetryAfter: 1001 * time.Millisecond}, nil
				}
				if test.name == "limit-unavailable" {
					return ratelimit.Decision{}, errors.New("SECRET storage failure")
				}
				return ratelimit.Decision{Allowed: true}, nil
			}))
			h := NewHandler(oneRoute{resolvedRoute}, invokeFunc(func(ctx context.Context, _ route.ResolvedRoute, _ []any) (any, error) {
				steps = append(steps, "rpc")
				caller := auth.CallerFromContext(ctx)
				if caller.UserID != 99 || caller.SessionID != "sid" {
					t.Fatalf("RPC identity lost: %+v", caller)
				}
				if test.name == "rpc" {
					return nil, errors.New("SECRET rpc failure")
				}
				return "ok", nil
			}), authenticator, limiter, false).(*handler)
			// 装配只发生在开始处理请求之前，运行期间不修改共享表。
			h.behaviors[rpcMethodKey{resolvedRoute.Route.InterfaceName, resolvedRoute.Route.MethodName}] = routeBehavior{
				prepareCaller: func(_ *http.Request, _ *auth.Caller) *requestFailure {
					steps = append(steps, "prepare")
					if test.name == "credentials" {
						return fail(400, "BAD_CREDENTIAL", "凭证错误")
					}
					return nil
				},
				parseArguments: func(request *http.Request, types []string) ([]any, error) {
					steps = append(steps, "arguments")
					if test.name == "media-type" {
						return nil, &contentTypeError{message: "需要 application/xml"}
					}
					return requestArguments(request, types)
				},
				rateLimitRule: &ratelimit.Rule{Name: "new-callback", Subject: ratelimit.User, Algorithm: ratelimit.Cooldown, Window: time.Minute, Limit: 1},
				buildSuccessResponse: func(any) (response, error) {
					steps = append(steps, "success")
					if test.name == "response" {
						return response{headers: http.Header{"Set-Cookie": {"must-not-leak=1"}}}, errors.New("invalid result")
					}
					return response{status: 200, body: []byte("accepted")}, nil
				},
				buildFailureResponse: func(failure *requestFailure) response {
					return response{status: failure.status, headers: http.Header{"Content-Type": {"text/plain"}}, body: []byte("rejected")}
				},
				noStore: true,
			}
			body := `{}`
			if test.name == "arguments" {
				body = `broken json`
			}
			request := jsonRequest("POST", resolvedRoute.Route.Path, body)
			if test.name != "identity" {
				request.AddCookie(&http.Cookie{Name: "sessionId", Value: "sid"})
			}
			out := httptest.NewRecorder()
			h.ServeHTTP(out, request)
			wantBody := "rejected"
			if test.name == "ok" {
				wantBody = "accepted"
			}
			if out.Code != test.status || out.Body.String() != wantBody || !reflect.DeepEqual(steps, test.steps) {
				t.Fatalf("response=%d %s steps=%v", out.Code, out.Body.String(), steps)
			}
			if len(out.Result().Cookies()) != 0 || out.Header().Get("Cache-Control") != "no-store" {
				t.Fatalf("unexpected headers: %v", out.Header())
			}
			if test.name == "limited" && out.Header().Get("Retry-After") != "2" {
				t.Fatal("custom failure response lost Retry-After")
			}
		})
	}
}
