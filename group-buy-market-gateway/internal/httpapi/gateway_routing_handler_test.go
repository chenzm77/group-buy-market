package httpapi

import (
	"context"
	"net/http"
	"net/http/httptest"
	"testing"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

func TestHandlerRejectsInvalidAndUnknownAuthRequests(t *testing.T) {
	registry := NewRegistry(false, nil, nil, nil)
	handler := newSingleRouteHandler(t, authResponseRoute("login"), nil, registry)
	for _, test := range []struct {
		method string
		path   string
		status int
	}{
		{http.MethodPost, "/api/auth/login", http.StatusBadRequest},
		{http.MethodPost, "/api/auth/login?source=test", http.StatusBadRequest},
		{http.MethodGet, "/api/auth/login", http.StatusNotFound},
		{http.MethodPost, "/api/unknown", http.StatusNotFound},
	} {
		t.Run(test.method+test.path, func(t *testing.T) {
			request := httptest.NewRequest(test.method, test.path, nil)
			response := httptest.NewRecorder()

			handler.ServeHTTP(response, request)

			if response.Code != test.status {
				t.Fatalf("status = %d, want %d", response.Code, test.status)
			}
			if test.status == http.StatusNotFound && response.Body.Len() != 0 {
				t.Fatalf("unknown route must have an empty response: %q", response.Body.String())
			}
		})
	}
}

func TestStandalonePlanChecksAnonymousAccess(t *testing.T) {
	for _, tc := range []struct {
		access route.Access
		status int
	}{
		{route.Public, http.StatusOK},
		{route.OptionalLogin, http.StatusOK},
		{route.Login, http.StatusUnauthorized},
		{route.Admin, http.StatusUnauthorized},
	} {
		t.Run(string(tc.access), func(t *testing.T) {
			resolved := publicQuery()
			resolved.Route.Access = tc.access
			called := false
			invoke := invokeWithIdentityFunc(func(_ context.Context, _ route.ResolvedRoute, _ []any, session *auth.Session, cookieSessionID, refreshToken string) (any, error) {
				called = true
				if session != nil || cookieSessionID != "" || refreshToken != "" {
					t.Fatal("standalone plan treated an unverified cookie as an identity or forwarded it")
				}
				return nil, nil
			})
			plan, err := NewRegistry(false, nil, invoke, nil).Compile(resolved)
			if err != nil {
				t.Fatal(err)
			}
			request := httptest.NewRequest("GET", resolved.Route.Path, nil)
			request.AddCookie(&http.Cookie{Name: "sessionId", Value: "unverified"})
			response := httptest.NewRecorder()
			plan.ServeHTTP(response, request)
			if response.Code != tc.status || called != (tc.status == http.StatusOK) {
				t.Fatalf("status=%d called=%v", response.Code, called)
			}
		})
	}
}

func newSingleRouteHandler(t *testing.T, resolved route.ResolvedRoute, authenticator *auth.Authenticator, registry *Registry) *gatewayRoutingHandler {
	t.Helper()
	plan, err := registry.Compile(resolved)
	if err != nil {
		t.Fatal(err)
	}
	resolved.ExecutionPlan = plan
	return NewGatewayRoutingHandler(oneRoute{resolved}, authenticator)
}
