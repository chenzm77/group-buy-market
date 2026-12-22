package httpapi

import (
	"context"
	"encoding/json"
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
		{"after-authorize", 403, []string{"identity", "afterAuthorize"}},
		{"credentials", 400, []string{"identity", "afterAuthorize", "arguments", "prepare"}},
		{"arguments", 400, []string{"identity", "afterAuthorize", "arguments"}},
		{"media-type", 415, []string{"identity", "afterAuthorize", "arguments"}},
		{"limited", 429, []string{"identity", "afterAuthorize", "arguments", "prepare", "limit"}},
		{"limit-unavailable", 503, []string{"identity", "afterAuthorize", "arguments", "prepare", "limit"}},
		{"rpc", 502, []string{"identity", "afterAuthorize", "arguments", "prepare", "limit", "rpc"}},
		{"response", 502, []string{"identity", "afterAuthorize", "arguments", "prepare", "limit", "rpc", "success"}},
		{"ok", 200, []string{"identity", "afterAuthorize", "arguments", "prepare", "limit", "rpc", "success"}},
	} {
		t.Run(test.name, func(t *testing.T) {
			var steps []string
			resolvedRoute := publicQuery()
			resolvedRoute.Route.HTTPMethod, resolvedRoute.Route.Access = "POST", route.Login
			resolvedRoute.Route.Backend.Dubbo.InterfaceName, resolvedRoute.Route.Backend.Dubbo.MethodName = "example.NewCallback", "receive"
			authenticator := auth.New(sessionFinder(func(context.Context, string) (*auth.Identity, error) {
				steps = append(steps, "identity")
				return &auth.Identity{SessionID: "sid", UserID: 99, Role: "USER"}, nil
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
			rpcClient := invokeWithIdentityFunc(func(_ context.Context, _ route.ResolvedRoute, _ []any, identity *auth.Identity, cookieSessionID, refreshToken string) (any, error) {
				steps = append(steps, "rpc")

				if identity == nil || identity.UserID != 99 || identity.SessionID != "sid" {
					t.Fatalf("RPC identity lost: %+v", identity)
				}
				if test.name == "rpc" {
					return nil, errors.New("SECRET rpc failure")
				}
				return "ok", nil
			})
			registry := NewRegistry(false, limiter, rpcClient, nil)

			resolvedRoute.Route.Behavior = route.Behavior{
				RequestAdapter:  "test-request.v1",
				ResponseAdapter: "test-response.v1",
				ErrorAdapter:    "test-error.v1",
				AfterAuthorize:  []route.Component{component("test-after-authorize.v1", `{}`)},
				BeforeInvoke: []route.Component{
					component("test-prepare.v1", `{}`),
					component("rate-limit.v1", `{"name":"new-callback","subject":"user","algorithm":"cooldown","windowMs":60000,"limit":1}`),
				},
				ResponsePlugins: []route.Component{component("set-response-headers.v1", `{"set":{"Cache-Control":"no-store"}}`)},
			}
			registry.afterAuthorize["test-after-authorize.v1"] = func(json.RawMessage, route.Route) (requestPlugin, error) {
				return func(routeRequest *routeRequest) *requestFailure {
					steps = append(steps, "afterAuthorize")
					if routeRequest.identity == nil || routeRequest.identity.UserID != 99 || routeRequest.dubboArguments != nil {
						t.Fatal("afterAuthorize must see the authorized caller before argument parsing")
					}
					if test.name == "after-authorize" {
						return fail(http.StatusForbidden, "DENIED", "拒绝请求")
					}
					return nil
				}, nil
			}
			registry.beforeInvoke["test-prepare.v1"] = func(json.RawMessage, route.Route) (requestPlugin, error) {
				return func(*routeRequest) *requestFailure {
					steps = append(steps, "prepare")
					if test.name == "credentials" {
						return fail(400, "BAD_CREDENTIAL", "凭证错误")
					}
					return nil
				}, nil
			}
			registry.requestAdapters["test-request.v1"] = func(request *http.Request, types []string) ([]any, error) {
				steps = append(steps, "arguments")
				if test.name == "media-type" {
					return nil, &contentTypeError{message: "需要 application/xml"}
				}
				return singleDTORequestAdapter(request, types)
			}
			registry.responseAdapters["test-response.v1"] = func(any) (response, error) {
				steps = append(steps, "success")
				if test.name == "response" {
					return response{headers: http.Header{"Set-Cookie": {"must-not-leak=1"}}}, errors.New("invalid result")
				}
				return response{status: 200, body: []byte("accepted")}, nil
			}
			registry.errorAdapters["test-error.v1"] = func(failure *requestFailure) response {
				return response{status: failure.status, headers: http.Header{"Content-Type": {"text/plain"}}, body: []byte("rejected")}
			}

			body := `{}`
			if test.name == "arguments" || test.name == "after-authorize" {
				body = `broken json`
			}
			request := jsonRequest("POST", resolvedRoute.Route.Path, body)
			if test.name != "identity" {
				request.AddCookie(&http.Cookie{Name: "sessionId", Value: "sid"})
			}
			out := httptest.NewRecorder()
			newSingleRouteHandler(t, resolvedRoute, authenticator, registry).ServeHTTP(out, request)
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
