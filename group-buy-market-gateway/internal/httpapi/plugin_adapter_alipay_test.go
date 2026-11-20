package httpapi

import (
	"context"
	"errors"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"reflect"
	"strings"
	"testing"
	"testing/iotest"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

func alipayNotifyRoute() route.ResolvedRoute {
	return route.ResolvedRoute{ServiceName: "group-buy-market-payment", Route: route.Route{
		Path: "/api/payments/alipay/notify", HTTPMethod: http.MethodPost, Access: route.Public, Backend: route.Backend{Type: "dubbo", Dubbo: &route.DubboBackend{InterfaceName: "com.github.chenzm77.payment.api.v1_0_0.IPaymentService", MethodName: "handleAlipayNotify",
			ParameterTypes: []string{"com.github.chenzm77.payment.api.v1_0_0.dto.AlipayNotifyCommandDTO"}}}, Behavior: alipayBehavior(),
	}}
}

func alipayFormRequest(path, body string) *http.Request {
	request := httptest.NewRequest(http.MethodPost, path, strings.NewReader(body))
	request.Header.Set("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
	return request
}

func TestAlipayArgumentsPreserveStringsAndWrapDTO(t *testing.T) {
	resolvedRoute := alipayNotifyRoute()
	params := map[string]any{
		"out_trade_no": "9007199254740993", "total_amount": "99.00",
		"trade_status": "TRADE_SUCCESS", "sign": "A+B/C==",
		"subject": " 拼团 & 新品=1 ", "empty": "", "literal_escape": "%2B",
		"future_field": "未知字段\r\n原样保留", "extra.name[]": "不按 GET 的嵌套写法解析",
	}
	form := make(url.Values, len(params))
	for name, value := range params {
		form.Set(name, value.(string))
	}
	want := []any{map[string]any{"params": params}}
	for _, path := range []string{resolvedRoute.Route.Path, "/api/payment-callback-alias"} {
		t.Run(path, func(t *testing.T) {
			resolvedRoute := resolvedRoute
			resolvedRoute.Route.Path = path
			request := alipayFormRequest(path, form.Encode())
			arguments, err := routeArgumentsForTest(request, resolvedRoute)
			if err != nil || !reflect.DeepEqual(arguments, want) {
				t.Fatalf("arguments = %#v, err = %v", arguments, err)
			}
		})
	}
}

func TestAlipayArgumentsRejectInvalidForm(t *testing.T) {
	for _, test := range []struct {
		name, method, body, contentType, query string
		parameterTypes                         []string
		contentTypeError                       bool
	}{
		{name: "empty", body: ""},
		{name: "empty-separators", body: "&&"},
		{name: "duplicate", body: "sign=a&sign=b"},
		{name: "decoded-duplicate", body: "sign=a&s%69gn=b"},
		{name: "empty-key", body: "=value"},
		{name: "class-hint", body: "class=example.Other"},
		{name: "encoded-class-hint", body: "cl%61ss=example.Other"},
		{name: "broken-escape", body: "sign=%zz"},
		{name: "partial-parse", body: "out_trade_no=P123&sign=%zz"},
		{name: "semicolon", body: "a=1;b=2"},
		{name: "mixed-query", body: "a=1", query: "?out_trade_no=other"},
		{name: "get", method: http.MethodGet, body: "a=1"},
		{name: "put", method: http.MethodPut, body: "a=1"},
		{name: "zero-parameter", body: "a=1", parameterTypes: []string{}},
		{name: "multiple-parameters", body: "a=1", parameterTypes: []string{"example.A", "example.B"}},
		{name: "json", body: `{"params":{}}`, contentType: "application/json", contentTypeError: true},
		{name: "text", body: "a=1", contentType: "text/plain", contentTypeError: true},
		{name: "multipart", body: "a=1", contentType: "multipart/form-data", contentTypeError: true},
		{name: "missing-content-type", body: "a=1", contentType: " ", contentTypeError: true},
		{name: "invalid-content-type", body: "a=1", contentType: "application/x-www-form-urlencoded; broken", contentTypeError: true},
	} {
		t.Run(test.name, func(t *testing.T) {
			resolvedRoute := alipayNotifyRoute()
			if test.parameterTypes != nil {
				resolvedRoute.Route.Backend.Dubbo.ParameterTypes = test.parameterTypes
			}
			request := alipayFormRequest(resolvedRoute.Route.Path+test.query, test.body)
			if test.method != "" {
				request.Method = test.method
			}
			if test.contentType != "" {
				request.Header.Set("Content-Type", strings.TrimSpace(test.contentType))
			}
			arguments, err := routeArgumentsForTest(request, resolvedRoute)
			if err == nil || arguments != nil {
				t.Fatalf("accepted invalid form: arguments=%#v err=%v", arguments, err)
			}
			if test.contentTypeError && !errors.Is(err, errAlipayContentType) {
				t.Fatalf("expected form content-type error, got %v", err)
			}
		})
	}
}

func TestAlipayArgumentsBoundBodyAndHandleReadFailure(t *testing.T) {
	resolvedRoute := alipayNotifyRoute()
	for _, size := range []int{maxRequestBodyBytes, maxRequestBodyBytes + 1} {
		request := alipayFormRequest(resolvedRoute.Route.Path, "a="+strings.Repeat("x", size-2))
		request.ContentLength = -1 // 未知长度的流式请求也必须受限。
		arguments, err := routeArgumentsForTest(request, resolvedRoute)
		if size == maxRequestBodyBytes {
			if err != nil || len(arguments) != 1 {
				t.Fatalf("boundary request rejected: %v", err)
			}
		} else {
			var tooLarge *http.MaxBytesError
			if !errors.As(err, &tooLarge) || arguments != nil {
				t.Fatalf("oversized body: arguments=%#v err=%v", arguments, err)
			}
		}
	}
	request := alipayFormRequest(resolvedRoute.Route.Path, "")
	request.Body = nil
	if _, err := routeArgumentsForTest(request, resolvedRoute); err == nil {
		t.Fatal("accepted nil Body")
	}
	readError := errors.New("body read failed")
	request.Body = io.NopCloser(iotest.ErrReader(readError))
	if arguments, err := routeArgumentsForTest(request, resolvedRoute); !errors.Is(err, readError) || arguments != nil {
		t.Fatalf("body read failure: arguments=%#v err=%v", arguments, err)
	}
}

func TestFormSupportDoesNotExpandToOtherRPCMethods(t *testing.T) {
	for _, test := range []struct{ interfaceName, methodName string }{
		{"example.OtherService", "handleAlipayNotify"},
		{"com.github.chenzm77.payment.api.v1_0_0.IPaymentService", "createPayment"},
	} {
		t.Run(test.interfaceName+"."+test.methodName, func(t *testing.T) {
			resolvedRoute := alipayNotifyRoute()
			resolvedRoute.Route.Behavior = route.DefaultBehavior() // 普通方案由声明选择，不靠接口名推断。
			resolvedRoute.Route.Backend.Dubbo.InterfaceName, resolvedRoute.Route.Backend.Dubbo.MethodName = test.interfaceName, test.methodName
			if _, err := routeArgumentsForTest(alipayFormRequest(resolvedRoute.Route.Path, "a=1"), resolvedRoute); !errors.Is(err, errJSONContentType) {
				t.Fatalf("ordinary RPC accepted form or returned wrong error: %v", err)
			}
			arguments, err := routeArgumentsForTest(jsonRequest(http.MethodPost, resolvedRoute.Route.Path, `{"a":"1"}`), resolvedRoute)
			if err != nil || !reflect.DeepEqual(arguments, []any{map[string]any{"a": "1"}}) {
				t.Fatalf("ordinary JSON handling changed: arguments=%#v err=%v", arguments, err)
			}
		})
	}
}

func TestAlipayCallbackWritesPlainSuccess(t *testing.T) {
	resolvedRoute := alipayNotifyRoute()
	resolvedRoute.Route.Path = "/api/payment-callback-alias"
	response := httptest.NewRecorder()
	request := alipayFormRequest(resolvedRoute.Route.Path, "out_trade_no=P123&sign=test")
	calls := 0
	newSingleRouteHandler(t, resolvedRoute, nil, NewRegistry(false, nil, invokeFunc(func(_ context.Context, _ route.ResolvedRoute, args []any) (any, error) {
		calls++
		params := args[0].(map[string]any)["params"].(map[string]any)
		if params["out_trade_no"] != "P123" || params["sign"] != "test" {
			t.Fatal("callback parameters lost")
		}
		value := "success"
		return &value, nil
	}), nil)).
		ServeHTTP(response, request)
	if calls != 1 || response.Code != http.StatusOK || response.Body.String() != "success" || !strings.HasPrefix(response.Header().Get("Content-Type"), "text/plain") {
		t.Fatalf("response = %d %s", response.Code, response.Body.String())
	}
}

// 验证参数解析确实经过装配表，而不是测试直接绕过普通/特殊方案的选择。
func routeArgumentsForTest(request *http.Request, resolvedRoute route.ResolvedRoute) ([]any, error) {
	registry := NewRegistry(false, nil, nil, nil)
	compiled, err := registry.Compile(resolvedRoute)
	if err != nil {
		return nil, err
	}
	return compiled.(*executionPlan).behavior.requestAdapter(request, resolvedRoute.Route.Backend.Dubbo.ParameterTypes)
}
