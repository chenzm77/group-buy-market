package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/apperror"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

func TestAppExceptionHTTPMapping(t *testing.T) {
	for category, status := range map[string]int{
		"INVALID_ARGUMENT": 400, "UNAUTHENTICATED": 401, "FORBIDDEN": 403,
		"NOT_FOUND": 404, "CONFLICT": 409, "INTERNAL": 500, "UNAVAILABLE": 503,
	} {
		t.Run(category, func(t *testing.T) {
			// code 故意用 "200"，验证 HTTP 只依赖 category，而不是猜测业务 code。
			err := fmt.Errorf("RPC wrapper: %w", &apperror.AppException{
				Code: "200", Info: "业务提示：\"库存\"不足", Category: &apperror.ErrorCategory{Name: category},
			})
			resolvedRoute := publicQuery()
			response := httptest.NewRecorder()
			newSingleRouteHandler(t, resolvedRoute, nil, NewRegistry(false, nil, invokeFunc(func(context.Context, route.ResolvedRoute, []any) (any, error) {
				return map[string]any{"secret": "not a successful value"}, err
			}), nil)).
				ServeHTTP(response, httptest.NewRequest("GET", resolvedRoute.Route.Path, nil))
			var body map[string]string
			if err := json.Unmarshal(response.Body.Bytes(), &body); err != nil {
				t.Fatal(err)
			}
			if response.Code != status || len(body) != 2 || body["code"] != "200" || body["info"] != "业务提示：\"库存\"不足" {
				t.Fatalf("response = %d %s", response.Code, response.Body.String())
			}
			if !strings.Contains(response.Header().Get("Content-Type"), "application/json") {
				t.Fatal("missing JSON content type")
			}
		})
	}
}

func TestInvalidAppExceptionsNeverBecomeSuccessOrLeakMessages(t *testing.T) {
	for _, e := range []*apperror.AppException{
		nil,
		{Code: "TEST", Info: "SECRET", Category: nil},
		{Code: "TEST", Info: "SECRET", Category: &apperror.ErrorCategory{Name: "SUCCESS"}},
		{Code: "TEST", Info: "SECRET", Category: &apperror.ErrorCategory{Name: "NEW_CATEGORY"}},
		{Code: " ", Info: "SECRET", Category: &apperror.ErrorCategory{Name: "CONFLICT"}},
		{Code: "TEST", Info: " ", Category: &apperror.ErrorCategory{Name: "CONFLICT"}},
	} {
		response := httptest.NewRecorder()
		resolvedRoute := publicQuery()
		newSingleRouteHandler(t, resolvedRoute, nil, NewRegistry(false, nil, invokeFunc(func(context.Context, route.ResolvedRoute, []any) (any, error) {
			return nil, e
		}), nil)).
			ServeHTTP(response, httptest.NewRequest("GET", resolvedRoute.Route.Path, nil))
		if response.Code != 502 || !strings.Contains(response.Body.String(), "INVALID_RPC_ERROR") || strings.Contains(response.Body.String(), "SECRET") {
			t.Fatalf("response = %d %s", response.Code, response.Body.String())
		}
	}
}

func TestRPCErrorCancellationDoesNotWriteResponse(t *testing.T) {
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	for _, test := range []struct {
		ctx context.Context
		err error
	}{
		{ctx, errors.New("late failure")},
		{context.Background(), fmt.Errorf("wrapped: %w", context.Canceled)},
	} {
		response := httptest.NewRecorder()
		resolvedRoute := publicQuery()
		newSingleRouteHandler(t, resolvedRoute, nil, NewRegistry(false, nil, invokeFunc(func(context.Context, route.ResolvedRoute, []any) (any, error) {
			return nil, test.err
		}), nil)).
			ServeHTTP(response, httptest.NewRequest("GET", resolvedRoute.Route.Path, nil).WithContext(test.ctx))
		if response.Body.Len() != 0 || len(response.Header()) != 0 {
			t.Fatal("canceled request wrote response")
		}
	}
}
