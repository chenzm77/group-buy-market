package server

import (
	"context"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

type testRoutes struct{}

func (testRoutes) Match(method, path string) (route.Match, bool) {
	return oneRoute{route.Entry{ServiceName: "group-buy-market-auth", Route: route.Route{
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

func TestServeAcceptsHTTPAndStopsOnCancellation(t *testing.T) {
	listener, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer listener.Close()

	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	serveResult := make(chan error, 1)
	go func() {
		serveResult <- Serve(ctx, listener, NewHandler(testRoutes{}, nil, nil, nil, false))
	}()

	transport := &http.Transport{}
	defer transport.CloseIdleConnections()
	client := &http.Client{Transport: transport, Timeout: 2 * time.Second}
	response, err := client.Get("http://" + listener.Addr().String() + "/api/not-implemented")
	if err != nil {
		t.Fatal(err)
	}
	body, readErr := io.ReadAll(response.Body)
	response.Body.Close()
	if readErr != nil {
		t.Fatal(readErr)
	}
	if response.StatusCode != http.StatusNotFound {
		t.Fatalf("status = %d, want %d", response.StatusCode, http.StatusNotFound)
	}
	if len(body) != 0 {
		t.Fatalf("placeholder must have an empty body: %q", body)
	}

	cancel()
	select {
	case err := <-serveResult:
		if err != nil {
			t.Fatalf("Serve returned an error on shutdown: %v", err)
		}
	case <-time.After(7 * time.Second):
		t.Fatal("Serve did not stop after cancellation")
	}

	if connection, err := net.DialTimeout("tcp", listener.Addr().String(), time.Second); err == nil {
		connection.Close()
		t.Fatal("listener still accepts connections after shutdown")
	}
}
