package server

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
			identities := auth.New(sessionFinder(func(_ context.Context, id string) (*auth.Session, error) {
				reads++
				if test.storeErr != nil || test.role == "" {
					return nil, test.storeErr
				}
				return &auth.Session{SessionID: id, UserID: 9007199254740993, Phone: "13800000000", Role: test.role}, nil
			}))
			entry := publicQuery()
			entry.Route.Access = test.access
			request := httptest.NewRequest("GET", entry.Route.Path, nil)
			if test.cookie != "" {
				request.AddCookie(&http.Cookie{Name: "sessionId", Value: test.cookie})
			}
			request.AddCookie(&http.Cookie{Name: "refreshToken", Value: "must-not-leak"})
			request.Header.Set("x-gbm-user-id", "1")
			request.Header.Set("x-gbm-role", "ADMIN")
			// 模拟已有传播上下文：保留追踪字段，但旧身份不能污染本次认证结果。
			previous := map[string]any{"traceparent": "test-trace", "x-gbm-user-id": "forged", "x-gbm-refresh-token": "forged"}
			request = request.WithContext(context.WithValue(request.Context(), constant.AttachmentKey, previous))
			invoker := invokeFunc(func(ctx context.Context, _ route.Entry, _ []any) (any, error) {
				calls++
				fields := ctx.Value(constant.AttachmentKey).(map[string]any)
				if fields["traceparent"] != "test-trace" || fields["x-gbm-refresh-token"] != nil {
					t.Fatalf("attachments=%v", fields)
				}
				if test.access == route.Public || test.role == "" {
					if fields["x-gbm-user-id"] != nil || fields["x-gbm-role"] != nil || fields["x-gbm-session-id"] != nil {
						t.Fatalf("anonymous identity leaked: %v", fields)
					}
				} else if fields["x-gbm-user-id"] != "9007199254740993" || fields["x-gbm-role"] != test.role || fields["x-gbm-session-id"] != "sid" || fields["x-gbm-phone"] != "13800000000" {
					t.Fatalf("incorrect trusted identity: %v", fields)
				}
				return map[string]any{"ok": true}, nil
			})
			response := httptest.NewRecorder()
			NewHandler(oneRoute{entry}, invoker, identities, nil, false).ServeHTTP(response, request)
			if response.Code != test.status || reads != test.reads || (calls == 1) != (test.status == 200) {
				t.Fatalf("status=%d reads=%d calls=%d body=%s", response.Code, reads, calls, response.Body.String())
			}
			if previous["x-gbm-user-id"] != "forged" || strings.Contains(response.Body.String(), "SECRET") {
				t.Fatal("mutated parent context or leaked error")
			}
		})
	}
}

func TestSpecialCredentialPreprocessing(t *testing.T) {
	for _, test := range []struct {
		method, cookies          string
		status                   int
		wantSession, wantRefresh string
	}{
		{"login", "sessionId=old; refreshToken=rt", 0, "", ""},
		{"refresh", "sessionId=expired; refreshToken=rt", 0, "", "rt"},
		{"refresh", "sessionId=expired", 401, "", ""},
		{"refresh", "refreshToken=a; refreshToken=b", 400, "", ""},
		{"logout", "sessionId=expired; refreshToken=rt", 0, "expired", "rt"},
		{"logout", "", 0, "", ""},
	} {
		t.Run(test.method+test.cookies, func(t *testing.T) {
			entry := publicQuery()
			entry.Route.InterfaceName, entry.Route.MethodName = authInterface, test.method
			request := httptest.NewRequest("POST", "/api/alias", nil)
			request.Header.Set("Cookie", test.cookies)
			request.Header.Set("x-gbm-refresh-token", "forged")
			identities := auth.New(sessionFinder(func(context.Context, string) (*auth.Session, error) {
				t.Fatal("PUBLIC auth routes must not require a valid Session")
				return nil, nil
			}))
			ctx, failure := prepareRequest(request, entry, identities)
			if test.status != 0 {
				if failure == nil || failure.status != test.status {
					t.Fatalf("failure=%+v", failure)
				}
				return
			}
			if failure != nil {
				t.Fatalf("failure=%+v", failure)
			}
			fields := ctx.Value(constant.AttachmentKey).(map[string]any)
			sessionID, _ := fields["x-gbm-session-id"].(string)
			refreshToken, _ := fields["x-gbm-refresh-token"].(string)
			if sessionID != test.wantSession || refreshToken != test.wantRefresh || fields["x-gbm-user-id"] != nil {
				t.Fatalf("attachments=%v", fields)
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
		entry := publicQuery()
		entry.Route.Access = route.Login
		request := httptest.NewRequest("GET", entry.Route.Path, nil)
		request.Header.Set("Cookie", test.cookie)
		_, failure := prepareRequest(request, entry, nil)
		if failure == nil || failure.status != test.status {
			t.Fatalf("failure=%+v", failure)
		}
	}
}

func TestConcurrentRequestsNeverShareIdentityAttachments(t *testing.T) {
	entry := publicQuery()
	entry.Route.Access = route.Login
	identities := auth.New(sessionFinder(func(_ context.Context, id string) (*auth.Session, error) {
		userID, _ := strconv.ParseInt(id, 10, 64)
		return &auth.Session{SessionID: id, UserID: userID, Role: "USER"}, nil
	}))
	handler := NewHandler(oneRoute{entry}, invokeFunc(func(ctx context.Context, _ route.Entry, args []any) (any, error) {
		fields := ctx.Value(constant.AttachmentKey).(map[string]any)
		if fields["x-gbm-user-id"] != args[0].(map[string]any)["expected"] {
			t.Error("cross-request identity contamination")
		}
		return nil, nil
	}), identities, nil, false)
	var workers sync.WaitGroup
	for i := 1; i <= 50; i++ {
		workers.Go(func() {
			id := strconv.Itoa(i)
			request := httptest.NewRequest("GET", entry.Route.Path+"?expected="+id, nil)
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
