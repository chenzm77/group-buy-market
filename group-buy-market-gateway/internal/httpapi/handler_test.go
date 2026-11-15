package httpapi

import (
	"net/http"
	"net/http/httptest"
	"testing"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

type testRoutes struct{}

func (testRoutes) Match(method, path string) (route.VersionSelector, bool) {
	return oneRoute{route.ResolvedRoute{ServiceName: "group-buy-market-auth", Route: route.Route{
		Path: "/api/auth/login", HTTPMethod: http.MethodPost, Access: route.Public,
		InterfaceName: "com.github.chenzm77.auth.api.IAuthService", MethodName: "login",
		ParameterTypes: []string{"com.github.chenzm77.auth.api.dto.PhoneCodeAuthRequestDTO"},
	}}}, method == http.MethodPost && path == "/api/auth/login"
}

func TestHandlerRejectsInvalidAndUnknownAuthRequests(t *testing.T) {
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

			NewHandler(testRoutes{}, nil, nil, nil, false).ServeHTTP(response, request)

			if response.Code != test.status {
				t.Fatalf("status = %d, want %d", response.Code, test.status)
			}
			if test.status == http.StatusNotFound && response.Body.Len() != 0 {
				t.Fatalf("unknown route must have an empty response: %q", response.Body.String())
			}
		})
	}
}
