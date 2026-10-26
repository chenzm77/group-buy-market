package server

import (
	"context"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"
)

func TestHandleRequestIsOnlyAPlaceholder(t *testing.T) {
	for _, method := range []string{http.MethodGet, http.MethodPost} {
		t.Run(method, func(t *testing.T) {
			request := httptest.NewRequest(method, "/api/not-implemented", nil)
			response := httptest.NewRecorder()

			handleRequest(response, request)

			if response.Code != http.StatusNotImplemented {
				t.Fatalf("status = %d, want %d", response.Code, http.StatusNotImplemented)
			}
			if response.Body.Len() != 0 {
				t.Fatalf("placeholder must not return a business response: %q", response.Body.String())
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
		serveResult <- Serve(ctx, listener)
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
	if response.StatusCode != http.StatusNotImplemented {
		t.Fatalf("status = %d, want %d", response.StatusCode, http.StatusNotImplemented)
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
