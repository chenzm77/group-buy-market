package httpapi

import (
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"reflect"
	"strings"
	"testing"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

type oneRoute struct{ resolvedRoute route.ResolvedRoute }

func (r oneRoute) Match(method, path string) (route.VersionSelector, bool) {
	return r, method == r.resolvedRoute.Route.HTTPMethod && path == r.resolvedRoute.Route.Path
}

type invokeFunc func(context.Context, route.ResolvedRoute, []any) (any, error)

func (f invokeFunc) Invoke(ctx context.Context, resolvedRoute route.ResolvedRoute, args []any, _ *auth.Session, _, _ string) (any, error) {
	return f(ctx, resolvedRoute, args)
}

type invokeWithIdentityFunc func(context.Context, route.ResolvedRoute, []any, *auth.Session, string, string) (any, error)

func (f invokeWithIdentityFunc) Invoke(ctx context.Context, resolvedRoute route.ResolvedRoute, args []any, session *auth.Session, cookieSessionID, refreshToken string) (any, error) {
	return f(ctx, resolvedRoute, args, session, cookieSessionID, refreshToken)
}

func publicQuery() route.ResolvedRoute {
	return route.ResolvedRoute{ServiceName: "goods", Route: route.Route{
		Path: "/api/goods/detail", HTTPMethod: "GET", Access: route.Public, Backend: route.Backend{Type: "dubbo", Dubbo: &route.DubboBackend{InterfaceName: "example.GoodsService", MethodName: "detail", ParameterTypes: []string{"example.Request"}}}, Behavior: route.DefaultBehavior(),
	}}
}

func TestPublicGETInvokesRouteAndNormalizesResult(t *testing.T) {
	resolvedRoute := publicQuery()
	rpcClient := invokeFunc(func(_ context.Context, got route.ResolvedRoute, args []any) (any, error) {
		if !reflect.DeepEqual(got, resolvedRoute) {
			t.Errorf("entry = %v", got)
		}
		want := []any{map[string]any{"spuId": "9007199254740993", "keyword": "拼团"}}
		if !reflect.DeepEqual(args, want) {
			t.Errorf("args = %#v", args)
		}
		return map[any]any{
			"class": "example.Response", "spuId": int64(9007199254740993),
			"items": []any{map[any]any{"class": "example.Item", "name": "商品"}},
		}, nil
	})
	response := httptest.NewRecorder()
	newSingleRouteHandler(t, resolvedRoute, nil, NewRegistry(false, nil, rpcClient, nil)).ServeHTTP(response,
		httptest.NewRequest("GET", "/api/goods/detail?spuId=9007199254740993&keyword=%E6%8B%BC%E5%9B%A2", nil))
	if response.Code != 200 || response.Body.String() != `{"items":[{"name":"商品"}],"spuId":9007199254740993}` {
		t.Fatalf("response = %d %s", response.Code, response.Body.String())
	}
	if !strings.Contains(response.Header().Get("Content-Type"), "application/json") {
		t.Fatal("missing JSON content type")
	}
}

func TestProtectedRoutesRejectMissingIdentityBeforeParsingArguments(t *testing.T) {
	for _, test := range []struct {
		method string
		access route.Access
	}{
		{"GET", route.Login}, {"GET", route.Admin}, {"POST", route.Login},
		{"PUT", route.Admin}, {"PATCH", route.Login}, {"DELETE", route.Admin},
	} {
		resolvedRoute := publicQuery()
		resolvedRoute.Route.HTTPMethod, resolvedRoute.Route.Access = test.method, test.access
		response := httptest.NewRecorder()
		newSingleRouteHandler(t, resolvedRoute, nil, NewRegistry(false, nil, invokeFunc(func(context.Context, route.ResolvedRoute, []any) (any, error) {
			t.Fatal("unimplemented security/special route reached RPC")
			return nil, nil
		}), nil)).
			ServeHTTP(response, httptest.NewRequest(test.method, resolvedRoute.Route.Path, nil))
		if response.Code != http.StatusUnauthorized {
			t.Fatalf("status = %d", response.Code)
		}
	}
}

func TestQueryArgumentRules(t *testing.T) {
	for _, query := range []string{"class=java.lang.Runtime", "x=1&x=2", "a.b=1", "a%5B0%5D=1", "=1", "x=%zz", "x=1;y=2"} {
		t.Run(query, func(t *testing.T) {
			request := httptest.NewRequest("GET", "/api/test", nil)
			request.URL.RawQuery = query
			if _, err := queryArguments(request, []string{"example.Request"}); err == nil {
				t.Fatal("accepted invalid query")
			}
		})
	}
	request := httptest.NewRequest("GET", "/api/test", nil)
	if args, err := queryArguments(request, nil); err != nil || len(args) != 0 {
		t.Fatalf("zero-arg = %v, %v", args, err)
	}
	if args, err := queryArguments(request, []string{"example.Request"}); err != nil || len(args[0].(map[string]any)) != 0 {
		t.Fatalf("empty DTO = %v, %v", args, err)
	}
	request.URL.RawQuery = "unexpected=1"
	if _, err := queryArguments(request, nil); err == nil {
		t.Fatal("zero-arg route accepted extra args")
	}
}

func TestHTTPFailuresAreSafeAndNeverSuccess(t *testing.T) {
	for _, test := range []struct {
		name, query string
		value       any
		err         error
		status      int
		code        string
	}{
		{"invalid-query", "?class=example.X", nil, nil, 400, "INVALID_ARGUMENT"},
		{"rpc-error", "", nil, errors.New("SECRET java stack trace"), 502, "RPC_FAILED"},
		{"timeout", "", nil, context.DeadlineExceeded, 504, "RPC_TIMEOUT"},
		{"bad-result", "", map[any]any{42: "x"}, nil, 502, "INVALID_RPC_RESPONSE"},
	} {
		t.Run(test.name, func(t *testing.T) {
			resolvedRoute := publicQuery()
			response := httptest.NewRecorder()
			newSingleRouteHandler(t, resolvedRoute, nil, NewRegistry(false, nil, invokeFunc(func(context.Context, route.ResolvedRoute, []any) (any, error) {
				if test.status == 400 {
					t.Fatal("invalid query reached RPC")
				}
				return test.value, test.err
			}), nil)).
				ServeHTTP(response, httptest.NewRequest("GET", resolvedRoute.Route.Path+test.query, nil))
			if response.Code != test.status || !strings.Contains(response.Body.String(), test.code) || strings.Contains(response.Body.String(), "SECRET") {
				t.Fatalf("response = %d %s", response.Code, response.Body.String())
			}
		})
	}
}

func TestJSONNormalizationRejectsCyclesWithoutPreparingResponse(t *testing.T) {
	cyclic := map[string]any{}
	cyclic["self"] = cyclic
	result, err := jsonResponseAdapter(cyclic)
	if err == nil {
		t.Fatal("accepted cycle")
	}
	if result.status != 0 || len(result.body) != 0 || len(result.headers) != 0 {
		t.Fatal("prepared incomplete response")
	}
}

func (r oneRoute) NeedsIdentity() bool                      { return false }
func (r oneRoute) Select(int64) (route.ResolvedRoute, bool) { return r.resolvedRoute, true }
