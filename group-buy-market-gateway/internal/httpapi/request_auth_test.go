package httpapi

import (
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"sync"
	"testing"

	"dubbo.apache.org/dubbo-go/v3/common/constant"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

type sessionFinder func(context.Context, string) (*auth.Session, error)

func (f sessionFinder) Find(ctx context.Context, id string) (*auth.Session, error) { return f(ctx, id) }

func TestIdentityPoliciesInHTTPHandler(t *testing.T) {
	for _, test := range []struct {
		name     string
		access   route.Access
		cookie   string
		role     string
		storeErr error
		status   int
		reads    int
	}{
		{"public-anonymous", route.Public, "", "", nil, 200, 0},
		{"public-ignores-session", route.Public, "sid", "ADMIN", nil, 200, 0},
		{"optional-anonymous", route.OptionalLogin, "", "", nil, 200, 0},
		{"optional-expired", route.OptionalLogin, "sid", "", nil, 200, 1},
		{"optional-user", route.OptionalLogin, "sid", "USER", nil, 200, 1},
		{"optional-redis-failure", route.OptionalLogin, "sid", "", errors.New("SECRET"), 503, 1},
		{"login-missing", route.Login, "", "", nil, 401, 0},
		{"login-expired", route.Login, "sid", "", nil, 401, 1},
		{"login-banned", route.Login, "sid", "", auth.ErrAccountBanned, 403, 1},
		{"admin-banned", route.Admin, "sid", "", auth.ErrAccountBanned, 403, 1},
		{"optional-banned", route.OptionalLogin, "sid", "", auth.ErrAccountBanned, 200, 1},
		{"login-user", route.Login, "sid", "USER", nil, 200, 1},
		{"login-admin", route.Login, "sid", "ADMIN", nil, 200, 1},
		{"admin-missing", route.Admin, "", "", nil, 401, 0},
		{"admin-user", route.Admin, "sid", "USER", nil, 403, 1},
		{"admin-admin", route.Admin, "sid", "ADMIN", nil, 200, 1},
		{"admin-outage", route.Admin, "sid", "", errors.New("SECRET"), 503, 1},
		{"corrupt-role", route.Login, "sid", "ROOT", nil, 503, 1},
		{"unknown-policy", route.Access("TYPO"), "", "", nil, 503, 0},
	} {
		t.Run(test.name, func(t *testing.T) {
			reads, calls := 0, 0
			var storedSession *auth.Session
			authenticator := auth.New(sessionFinder(func(_ context.Context, id string) (*auth.Session, error) {
				reads++
				if test.storeErr != nil || test.role == "" {
					return nil, test.storeErr
				}
				storedSession = &auth.Session{SessionID: id, UserID: 9007199254740993, Role: test.role}
				return storedSession, nil
			}))
			resolvedRoute := publicQuery()
			resolvedRoute.Route.Access = test.access
			request := httptest.NewRequest("GET", resolvedRoute.Route.Path, nil)
			if test.cookie != "" {
				request.AddCookie(&http.Cookie{Name: "sessionId", Value: test.cookie})
			}
			request.AddCookie(&http.Cookie{Name: "refreshToken", Value: "must-not-leak"})
			request.Header.Set("x-gbm-user-id", "1")
			request.Header.Set("x-gbm-role", "ADMIN")
			// 模拟已有传播上下文：保留追踪字段，但旧身份不能污染本次认证结果。
			previous := map[string]any{"traceparent": "test-trace", "x-gbm-user-id": "forged", "x-gbm-refresh-token": "forged"}
			request = request.WithContext(context.WithValue(request.Context(), constant.AttachmentKey, previous))
			rpcClient := invokeWithIdentityFunc(func(_ context.Context, _ route.ResolvedRoute, _ []any, session *auth.Session, cookieSessionID, refreshToken string) (any, error) {
				calls++

				if refreshToken != "" || cookieSessionID != "" {
					t.Fatal("ordinary route forwarded refresh credential")
				}
				if test.access == route.Public || test.role == "" {
					if session != nil {
						t.Fatalf("anonymous identity leaked: %+v", session)
					}
				} else if session == nil || session != storedSession {
					t.Fatalf("incorrect trusted identity: %+v", session)
				}
				return map[string]any{"ok": true}, nil
			})
			response := httptest.NewRecorder()
			newSingleRouteHandler(t, resolvedRoute, authenticator, NewRegistry(false, nil, rpcClient, nil)).ServeHTTP(response, request)
			if response.Code != test.status || reads != test.reads || (calls == 1) != (test.status == 200) {
				t.Fatalf("status=%d reads=%d calls=%d body=%s", response.Code, reads, calls, response.Body.String())
			}
			if test.status == 403 && errors.Is(test.storeErr, auth.ErrAccountBanned) &&
				!strings.Contains(response.Body.String(), "USER_BANNED") {
				t.Fatalf("wrong account ban response: %s", response.Body.String())
			}
			if previous["x-gbm-user-id"] != "forged" || strings.Contains(response.Body.String(), "SECRET") {
				t.Fatal("mutated parent context or leaked error")
			}
		})
	}
}

func TestCredentialsBeforeRPC(t *testing.T) {
	for _, test := range []struct {
		method, cookies, body    string
		status                   int
		wantSession, wantRefresh string
	}{
		{"login", "sessionId=old; refreshToken=rt", `{"phone":"13800000000"}`, 200, "", ""},
		{"refresh", "sessionId=expired; refreshToken=rt", "", 200, "", "rt"},
		{"refresh", "sessionId=expired", "", 401, "", ""},
		{"refresh", "", "broken json", 400, "", ""},
		{"refresh", "refreshToken=a; refreshToken=b", "", 400, "", ""},
		{"logout", "sessionId=expired; refreshToken=rt", "", 200, "expired", "rt"},
		{"logout", "", "", 200, "", ""},
	} {
		t.Run(test.method+test.cookies+test.body, func(t *testing.T) {
			resolvedRoute := authResponseRoute(test.method)
			httpRequest := jsonRequest("POST", resolvedRoute.Route.Path, test.body)
			httpRequest.Header.Set("Cookie", test.cookies)
			httpRequest.Header.Set("x-gbm-refresh-token", "forged")
			authenticator := auth.New(sessionFinder(func(context.Context, string) (*auth.Session, error) {
				t.Fatal("PUBLIC auth routes must not require a valid Session")
				return nil, nil
			}))
			calls := 0
			rpc := invokeWithIdentityFunc(func(_ context.Context, _ route.ResolvedRoute, _ []any, session *auth.Session, cookieSessionID, refreshToken string) (any, error) {
				calls++

				if cookieSessionID != test.wantSession || refreshToken != test.wantRefresh || session != nil {
					t.Fatal("unexpected identity or forwarded credentials")
				}
				if test.method == "logout" {
					return nil, nil
				}
				return authTokenResult(), nil
			})
			out := httptest.NewRecorder()
			newSingleRouteHandler(t, resolvedRoute, authenticator, NewRegistry(false, allowTestLogin(), rpc, nil)).ServeHTTP(out, httpRequest)
			if out.Code != test.status || (out.Code == http.StatusOK && calls != 1) || (out.Code != http.StatusOK && calls != 0) {
				t.Fatalf("status=%d calls=%d", out.Code, calls)
			}
		})
	}
}

func TestIdentityCookieAmbiguityAndMissingStore(t *testing.T) {
	for _, test := range []struct {
		cookie string
		status int
	}{
		{"sessionId=a; sessionId=b", 400},
		{"sessionId=" + strings.Repeat("a", 257), 400},
		{"sessionId=a", 503},
	} {
		resolvedRoute := publicQuery()
		resolvedRoute.Route.Access = route.Login
		request := httptest.NewRequest("GET", resolvedRoute.Route.Path, nil)
		request.Header.Set("Cookie", test.cookie)
		_, failure := (&requestAuth{request: request}).authorize(resolvedRoute.Route.Access)
		if failure == nil || failure.status != test.status {
			t.Fatalf("failure=%+v", failure)
		}
	}
}

func TestAttachCookieCredentialsOnAnotherDubboRoute(t *testing.T) {
	resolved := publicQuery()
	resolved.Route.Behavior.BeforeInvoke = []route.Component{
		component("attach-cookie-credentials.v1", `{"required":["sessionId"],"optional":["refreshToken"]}`),
	}
	for _, tc := range []struct {
		cookies string
		status  int
		code    string
		refresh string
	}{
		{"sessionId=s", 200, "", ""},
		{"sessionId=s; refreshToken=r", 200, "", "r"},
		{"refreshToken=r", 401, "SESSION_ID_REQUIRED", ""},
		{"sessionId=s; refreshToken=r; refreshToken=s", 400, "INVALID_CREDENTIAL", ""},
	} {
		t.Run(tc.cookies, func(t *testing.T) {
			calls := 0
			invoke := invokeWithIdentityFunc(func(_ context.Context, _ route.ResolvedRoute, _ []any, session *auth.Session, cookieSessionID, refreshToken string) (any, error) {
				calls++
				if session != nil || cookieSessionID != "s" || refreshToken != tc.refresh {
					t.Fatal("unexpected identity or forwarded credentials")
				}
				return nil, nil
			})
			r := httptest.NewRequest("GET", resolved.Route.Path, nil)
			r.Header.Set("Cookie", tc.cookies)
			out := httptest.NewRecorder()
			newSingleRouteHandler(t, resolved, nil, NewRegistry(false, nil, invoke, nil)).ServeHTTP(out, r)
			if out.Code != tc.status || !strings.Contains(out.Body.String(), tc.code) || (calls == 1) != (tc.status == 200) {
				t.Fatalf("status=%d body=%s calls=%d", out.Code, out.Body.String(), calls)
			}
		})
	}
}

func TestConcurrentRequestsNeverShareIdentityAttachments(t *testing.T) {
	resolvedRoute := publicQuery()
	resolvedRoute.Route.Access = route.Login
	authenticator := auth.New(sessionFinder(func(_ context.Context, id string) (*auth.Session, error) {
		userID, _ := strconv.ParseInt(id, 10, 64)
		return &auth.Session{SessionID: id, UserID: userID, Role: "USER"}, nil
	}))
	handler := newSingleRouteHandler(t, resolvedRoute, authenticator, NewRegistry(false, nil, invokeWithIdentityFunc(func(_ context.Context, _ route.ResolvedRoute, args []any, session *auth.Session, cookieSessionID, refreshToken string) (any, error) {

		if session == nil || strconv.FormatInt(session.UserID, 10) != args[0].(map[string]any)["expected"] {
			t.Error("cross-request identity contamination")
		}
		return nil, nil
	}), nil))

	var workers sync.WaitGroup
	for i := 1; i <= 50; i++ {
		workers.Go(func() {
			id := strconv.Itoa(i)
			request := httptest.NewRequest("GET", resolvedRoute.Route.Path+"?expected="+id, nil)
			request.AddCookie(&http.Cookie{Name: "sessionId", Value: id})
			response := httptest.NewRecorder()
			handler.ServeHTTP(response, request)
			if response.Code != 200 {
				t.Errorf("status=%d", response.Code)
			}
		})
	}
	workers.Wait()
}
