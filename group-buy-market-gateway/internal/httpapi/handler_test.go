package httpapi

import (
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

func newSingleRouteHandler(t *testing.T, resolved route.ResolvedRoute, authenticator *auth.Authenticator, registry *Registry) *handler {
	t.Helper()
	plan, err := registry.Compile(resolved)
	if err != nil {
		t.Fatal(err)
	}
	resolved.Handler = plan
	return NewHandler(oneRoute{resolved}, authenticator)
}
