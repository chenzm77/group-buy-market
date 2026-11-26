package httpapi

import (
	"context"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/http/cookiejar"
	"net/http/httptest"
	"net/url"
	"os"
	"strings"
	"sync/atomic"
	"testing"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/apperror"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/ratelimit"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

func authResponseRoute(method string) route.ResolvedRoute {
	resolvedRoute := publicQuery()
	resolvedRoute.Route.Path, resolvedRoute.Route.HTTPMethod = "/api/auth/"+method, "POST"
	resolvedRoute.Route.Backend.Dubbo.InterfaceName, resolvedRoute.Route.Backend.Dubbo.MethodName = authInterface, method
	resolvedRoute.Route.Backend.Dubbo.ParameterTypes = nil
	if method == "login" {
		resolvedRoute.Route.Backend.Dubbo.ParameterTypes = []string{"example.LoginRequest"}
	}
	resolvedRoute.Route.Behavior = authBehavior(method)
	return resolvedRoute
}

func authTokenResult() map[any]any {
	return map[any]any{
		"class": "example.AuthTokenIssueResultDTO", "internalSecret": "SECRET-outer",
		"user": map[any]any{"class": "example.AuthUserDTO", "publicUserId": "U1001", "phone": "13800000000",
			"nickname": "用户", "avatar": nil, "role": "USER", "internalSecret": "SECRET-user"},
		"credential": map[any]any{"class": "example.AuthCredentialDTO", "sessionId": "SECRET-session",
			"refreshTokenId": "SECRET-refresh", "sessionTtlSeconds": int64(1800), "refreshTokenTtlSeconds": int64(604800)},
	}
}

func allowTestLogin() *ratelimit.Limiter {
	return ratelimit.New(quotaFunc(func(context.Context, string, ratelimit.Algorithm, int, time.Duration) (ratelimit.Decision, error) {
		return ratelimit.Decision{Allowed: true}, nil
	}))
}

func TestLoginAndRefreshWriteOnlyPublicUserAndCookies(t *testing.T) {
	for _, method := range []string{"login", "refresh"} {
		for _, secure := range []bool{false, true} {
			t.Run(method+fmt.Sprint(secure), func(t *testing.T) {
				resolvedRoute := authResponseRoute(method)
				resolvedRoute.Route.Path = "/api/custom-auth-alias" // 专用处理不能依赖原始 URL。
				body := ""
				if method == "login" {
					body = `{"phone":"13800000000","code":"1234"}`
				}
				request := jsonRequest("POST", resolvedRoute.Route.Path, body)
				request.AddCookie(&http.Cookie{Name: "refreshToken", Value: "old-refresh"})
				// 不根据客户端可伪造的转发头改变 Secure 策略。
				request.Header.Set("X-Forwarded-Proto", "https")
				calls := 0
				response := httptest.NewRecorder()
				newSingleRouteHandler(t, resolvedRoute, nil, NewRegistry(secure, allowTestLogin(), invokeFunc(func(_ context.Context, _ route.ResolvedRoute, args []any) (any, error) {
					calls++
					if (method == "login" && len(args) != 1) || (method == "refresh" && len(args) != 0) {
						t.Fatal("wrong arguments")
					}
					var value any = authTokenResult()
					return &value, nil
				}), nil)).
					ServeHTTP(response, request)
				if calls != 1 || response.Code != 200 || strings.Contains(response.Body.String(), "SECRET") || strings.Contains(response.Body.String(), "credential") {
					t.Fatalf("response=%d %s calls=%d", response.Code, response.Body.String(), calls)
				}
				if response.Body.String() != `{"user":{"avatar":null,"nickname":"用户","phone":"13800000000","publicUserId":"U1001","role":"USER"}}` || response.Header().Get("Cache-Control") != "no-store" {
					t.Fatalf("unexpected public body/headers: %s %v", response.Body.String(), response.Header())
				}
				cookies := response.Result().Cookies()
				wantCookies := []struct {
					name, path, value string
					maxAge            int
				}{
					{"sessionId", "/", "SECRET-session", 1800},
					{"refreshToken", "/api/auth", "SECRET-refresh", 604800},
					{"refreshToken", "/", "", -1},
				}
				if len(cookies) != len(wantCookies) {
					t.Fatalf("cookies = %v", cookies)
				}
				for i, cookie := range cookies {
					want := wantCookies[i]
					if cookie.Name != want.name || cookie.Path != want.path || cookie.Value != want.value ||
						cookie.MaxAge != want.maxAge || cookie.Domain != "" || !cookie.HttpOnly ||
						cookie.Secure != secure || cookie.SameSite != http.SameSiteLaxMode {
						t.Fatalf("wrong cookie attributes: %v", cookie)
					}
				}
			})
		}
	}
}

func TestInvalidAuthResultNeverSetsPartialCookies(t *testing.T) {
	for _, name := range []string{"nil", "no-user", "no-credential", "bad-user-field", "empty-session", "bad-refresh", "zero-ttl", "wrong-ttl-type"} {
		t.Run(name, func(t *testing.T) {
			fields := authTokenResult()
			credential := fields["credential"].(map[any]any)
			var value any = fields
			switch name {
			case "nil":
				value = nil
			case "no-user":
				delete(fields, "user")
			case "no-credential":
				delete(fields, "credential")
			case "bad-user-field":
				fields["user"].(map[any]any)["nickname"] = map[string]any{"token": "SECRET"}
			case "empty-session":
				credential["sessionId"] = ""
			case "bad-refresh":
				credential["refreshTokenId"] = "SECRET\r\nInjected: header"
			case "zero-ttl":
				credential["refreshTokenTtlSeconds"] = int64(0)
			case "wrong-ttl-type":
				credential["refreshTokenTtlSeconds"] = float64(604800)
			}
			response := httptest.NewRecorder()
			resolvedRoute := authResponseRoute("refresh")
			request := httptest.NewRequest("POST", resolvedRoute.Route.Path, nil)
			request.AddCookie(&http.Cookie{Name: "refreshToken", Value: "existing"})
			newSingleRouteHandler(t, resolvedRoute, nil, NewRegistry(false, nil, invokeFunc(func(context.Context, route.ResolvedRoute, []any) (any, error) { return value, nil }), nil)).ServeHTTP(response, request)
			if response.Code != 502 || len(response.Header().Values("Set-Cookie")) != 0 || strings.Contains(response.Body.String(), "SECRET") {
				t.Fatalf("partial/unsafe response = %d %s %v", response.Code, response.Body.String(), response.Header())
			}
		})
	}
}

func TestLogoutClearsCookiesOnlyAfterSuccessfulVoidRPC(t *testing.T) {
	for _, test := range []struct {
		value  any
		err    error
		status int
	}{
		{nil, nil, 200}, {nil, errors.New("SECRET backend failure"), 502}, {"unexpected", nil, 502},
	} {
		resolvedRoute := authResponseRoute("logout")
		response := httptest.NewRecorder()
		newSingleRouteHandler(t, resolvedRoute, nil, NewRegistry(true, nil, invokeFunc(func(context.Context, route.ResolvedRoute, []any) (any, error) { return test.value, test.err }), nil)).
			ServeHTTP(response, httptest.NewRequest("POST", resolvedRoute.Route.Path, nil))
		if response.Code != test.status || strings.Contains(response.Body.String(), "SECRET") {
			t.Fatalf("response = %d %s", response.Code, response.Body.String())
		}
		cookies := response.Result().Cookies()
		if test.status != 200 {
			if len(cookies) != 0 {
				t.Fatal("failed logout cleared credentials")
			}
			continue
		}
		wantCookies := [][2]string{{"sessionId", "/"}, {"refreshToken", "/api/auth"}, {"refreshToken", "/"}}
		if len(cookies) != len(wantCookies) || response.Body.String() != "null" {
			t.Fatal("wrong logout response")
		}
		for i, cookie := range cookies {
			if cookie.Name != wantCookies[i][0] || cookie.Path != wantCookies[i][1] ||
				cookie.MaxAge != -1 || !cookie.Expires.Before(time.Now()) || cookie.Domain != "" ||
				!cookie.HttpOnly || !cookie.Secure || cookie.SameSite != http.SameSiteLaxMode {
				t.Fatalf("wrong deletion cookie: %v", cookie)
			}
		}
	}
}

type authFlowRoutes map[route.Key]route.ResolvedRoute

func (routes authFlowRoutes) Match(method, path string) (route.VersionSelector, bool) {
	resolved, ok := routes[route.Key{Method: method, Path: path}]
	return oneRoute{resolved}, ok
}

func TestAuthCookieRoundTripThroughHTTP(t *testing.T) {
	var calls atomic.Int32
	rpcClient := invokeWithIdentityFunc(func(_ context.Context, resolvedRoute route.ResolvedRoute, _ []any, session *auth.Session, cookieSessionID, refreshToken string) (any, error) {
		calls.Add(1)

		if resolvedRoute.Route.Backend.Dubbo.MethodName == "refresh" || resolvedRoute.Route.Backend.Dubbo.MethodName == "logout" {
			if refreshToken != "SECRET-refresh" {
				t.Error("refresh cookie did not reach Auth")
				return nil, errors.New("missing refresh")
			}
		}
		if resolvedRoute.Route.Backend.Dubbo.MethodName == "logout" {
			if cookieSessionID != "SECRET-session" {
				t.Error("session cookie did not reach logout")
				return nil, errors.New("missing session")
			}
			return nil, nil
		}
		return authTokenResult(), nil
	})
	registry := NewRegistry(false, allowTestLogin(), rpcClient, nil)
	routes := make(authFlowRoutes)
	raw, err := os.ReadFile("../../testdata/contracts/schema3-auth.json")
	if err != nil {
		t.Fatal(err)
	}
	manifest, err := route.ParseManifest("group-buy-market-auth-gateway-api-1.0.0.json", string(raw))
	if err != nil {
		t.Fatal(err)
	}
	for _, manifestRoute := range manifest.Routes {
		resolved := route.ResolvedRoute{ServiceName: manifest.ServiceName, ServiceVersion: manifest.ServiceVersion, Route: manifestRoute}
		plan, err := registry.Compile(resolved)
		if err != nil {
			t.Fatal(err)
		}
		resolved.ExecutionPlan = plan
		routes[route.Key{Method: resolved.Route.HTTPMethod, Path: resolved.Route.Path}] = resolved
	}
	server := httptest.NewServer(NewGatewayRoutingHandler(routes, nil))
	defer server.Close()
	jar, _ := cookiejar.New(nil)
	client := &http.Client{Jar: jar, Timeout: 3 * time.Second}
	authURL, _ := url.Parse(server.URL + "/api/auth/refresh")
	businessURL, _ := url.Parse(server.URL + "/api/orders/create")
	jar.SetCookies(businessURL, []*http.Cookie{{Name: "refreshToken", Value: "legacy-token", Path: "/"}})
	for _, operation := range []string{"login", "refresh", "logout"} {
		body := ""
		if operation == "login" {
			body = `{"phone":"13800000000","code":"1234"}`
		}
		response, err := client.Post(server.URL+"/api/auth/"+operation, "application/json", strings.NewReader(body))
		if err != nil {
			t.Fatal(err)
		}
		data, err := io.ReadAll(response.Body)
		response.Body.Close()
		if err != nil || response.StatusCode != 200 || strings.Contains(string(data), "SECRET") {
			t.Fatalf("%s: %d %s %v", operation, response.StatusCode, data, err)
		}
		authCookies := jar.Cookies(authURL)
		businessCookies := jar.Cookies(businessURL)
		if operation == "logout" {
			if len(authCookies) != 0 || len(businessCookies) != 0 {
				t.Fatal("logout did not delete credentials")
			}
			continue
		}
		if len(authCookies) != 2 {
			t.Fatalf("%s: expected session and a single refresh token on auth requests", operation)
		}
		if len(businessCookies) != 1 || businessCookies[0].Name != "sessionId" {
			t.Fatalf("%s: business requests should carry only the session cookie", operation)
		}
	}
	if calls.Load() != 3 {
		t.Fatalf("calls = %d", calls.Load())
	}
}

func TestAlipayFailuresArePlainTextAndNeverAcknowledge(t *testing.T) {
	for _, test := range []struct {
		name, form string
		value      any
		err        error
		status     int
	}{
		{"parse-error", "sign=%zz", nil, nil, 400},
		{"wrong-result", "sign=x", "SECRET result", nil, 502},
		{"nil-result", "sign=x", nil, nil, 502},
		{"object-result", "sign=x", map[string]any{"result": "success"}, nil, 502},
		{"rpc-error", "sign=x", nil, errors.New("SECRET internal error"), 502},
		{"timeout", "sign=x", nil, context.DeadlineExceeded, 504},
		{"business-error", "sign=x", nil, &apperror.AppException{Code: "PAY_BAD_SIGN", Info: "SECRET error", Category: &apperror.ErrorCategory{Name: "INVALID_ARGUMENT"}}, 400},
	} {
		t.Run(test.name, func(t *testing.T) {
			resolvedRoute := alipayNotifyRoute()
			response := httptest.NewRecorder()
			calls := 0
			newSingleRouteHandler(t, resolvedRoute, nil, NewRegistry(false, nil, invokeFunc(func(context.Context, route.ResolvedRoute, []any) (any, error) { calls++; return test.value, test.err }), nil)).
				ServeHTTP(response, alipayFormRequest(resolvedRoute.Route.Path, test.form))
			if response.Code != test.status || response.Body.String() != "failure" || !strings.HasPrefix(response.Header().Get("Content-Type"), "text/plain") || len(response.Result().Cookies()) != 0 {
				t.Fatalf("response = %d %s %v", response.Code, response.Body.String(), response.Header())
			}
			if test.name == "parse-error" && calls != 0 {
				t.Fatal("malformed callback reached RPC")
			}
		})
	}
}
