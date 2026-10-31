package server

import (
	"context"
	"net/http"
	"net/http/httptest"
	"reflect"
	"strings"
	"testing"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

func jsonRequest(method, path, body string) *http.Request {
	request := httptest.NewRequest(method, path, strings.NewReader(body))
	request.Header.Set("Content-Type", "application/json; charset=utf-8")
	return request
}

func TestNonGETMethodsBuildNestedDTOAndInvoke(t *testing.T) {
	for _, method := range []string{"POST", "PUT", "PATCH", "DELETE"} {
		t.Run(method, func(t *testing.T) {
			entry := publicQuery()
			entry.Route.HTTPMethod = method
			called := false
			invoker := invokeFunc(func(_ context.Context, got route.Entry, args []any) (any, error) {
				called = true
				want := []any{map[string]any{
					"spuId": int64(9007199254740993), "enabled": true, "remark": nil,
					"amount": "1234567890.12345678901234567890",
					"min":    int64(-9223372036854775808), "max": int64(9223372036854775807),
					"huge": "9223372036854775808", "ratio": "1.25e-3",
					"items": []any{map[string]any{"skuId": int64(42), "tags": []any{"拼团", "新品"}}, nil},
					"empty": map[string]any{}, "list": []any{},
				}}
				if !reflect.DeepEqual(got, entry) || !reflect.DeepEqual(args, want) {
					t.Fatalf("entry=%#v args=%#v", got, args)
				}
				return map[string]any{"accepted": true}, nil
			})
			response := httptest.NewRecorder()
			NewHandler(oneRoute{entry}, invoker, nil, nil).ServeHTTP(response, jsonRequest(method, entry.Route.Path, `{
				"spuId":9007199254740993,"enabled":true,"remark":null,
				"amount":1234567890.12345678901234567890,
				"min":-9223372036854775808,"max":9223372036854775807,
				"huge":9223372036854775808,"ratio":1.25e-3,
				"items":[{"skuId":42,"tags":["拼团","新品"]},null],"empty":{},"list":[]
			}`))
			if !called || response.Code != http.StatusOK || response.Body.String() != `{"accepted":true}` {
				t.Fatalf("called=%v response=%d %s", called, response.Code, response.Body.String())
			}
		})
	}
}

func TestBodyArgumentValidation(t *testing.T) {
	for _, test := range []struct {
		name, body, contentType, query string
		status                         int
	}{
		{"empty", "", "application/json", "", 400},
		{"null", "null", "application/json", "", 400},
		{"array", "[]", "application/json", "", 400},
		{"string", `"text"`, "application/json", "", 400},
		{"number", "42", "application/json", "", 400},
		{"boolean", "true", "application/json", "", 400},
		{"broken", `{"a":`, "application/json", "", 400},
		{"two-objects", `{} {}`, "application/json", "", 400},
		{"trailing-null", `{} null`, "application/json", "", 400},
		{"trailing-junk", `{} junk`, "application/json", "", 400},
		{"class", `{"class":"java.lang.Runtime"}`, "application/json", "", 400},
		{"nested-class", `{"items":[{"class":"example.Other"}]}`, "application/json", "", 400},
		{"escaped-class", `{"\u0063lass":"example.Other"}`, "application/json", "", 400},
		{"too-deep", strings.Repeat(`{"a":`, 66) + "null" + strings.Repeat("}", 66), "application/json", "", 400},
		{"mixed-query-body", `{}`, "application/json", "?a=1", 400},
		{"form", "a=1", "application/x-www-form-urlencoded", "", 415},
		{"text", `{}`, "text/plain", "", 415},
		{"missing-content-type", `{}`, "", "", 415},
		{"invalid-content-type", `{}`, "application/json; broken", "", 415},
		{"too-large", `{"a":"` + strings.Repeat("x", maxRequestBodyBytes) + `"}`, "application/json", "", 413},
	} {
		t.Run(test.name, func(t *testing.T) {
			entry := publicQuery()
			entry.Route.HTTPMethod = "POST"
			request := jsonRequest("POST", entry.Route.Path+test.query, test.body)
			request.Header.Set("Content-Type", test.contentType)
			// 不依赖 Content-Length 判断大小，流式/chunked 请求同样受限。
			request.ContentLength = -1
			response := httptest.NewRecorder()
			NewHandler(oneRoute{entry}, invokeFunc(func(context.Context, route.Entry, []any) (any, error) {
				t.Fatal("invalid payload reached RPC")
				return nil, nil
			}), nil, nil).ServeHTTP(response, request)
			if response.Code != test.status {
				t.Fatalf("response = %d %s", response.Code, response.Body.String())
			}
		})
	}
}

func TestZeroArgumentAndEmptyDTOBodies(t *testing.T) {
	for _, body := range []string{"", " \n ", "{}", " {} \n"} {
		entry := publicQuery()
		entry.Route.HTTPMethod, entry.Route.ParameterTypes = "POST", nil
		called := false
		response := httptest.NewRecorder()
		NewHandler(oneRoute{entry}, invokeFunc(func(_ context.Context, _ route.Entry, args []any) (any, error) {
			called = true
			if len(args) != 0 {
				t.Fatalf("zero-arg method received %#v", args)
			}
			return nil, nil
		}), nil, nil).ServeHTTP(response, jsonRequest("POST", entry.Route.Path, body))
		if !called || response.Code != 200 || response.Body.String() != "null" {
			t.Fatalf("body=%q response=%d %s", body, response.Code, response.Body.String())
		}
	}
	if _, err := bodyArguments(jsonRequest("POST", "/api/test", `{"extra":1}`), nil); err == nil {
		t.Fatal("zero-arg method accepted fields")
	}
	if _, err := bodyArguments(jsonRequest("POST", "/api/test", `{}`), []string{"example.A", "example.B"}); err == nil {
		t.Fatal("accepted multiple RPC parameters")
	}
	args, err := bodyArguments(jsonRequest("POST", "/api/test", `{}`), []string{"example.Request"})
	if err != nil || !reflect.DeepEqual(args, []any{map[string]any{}}) {
		t.Fatalf("empty DTO = %#v, %v", args, err)
	}
}

func TestGETRejectsBody(t *testing.T) {
	request := jsonRequest("GET", "/api/test?a=1", `{"a":2}`)
	if _, err := requestArguments(request, []string{"example.Request"}); err == nil {
		t.Fatal("GET accepted body")
	}
}

func TestSpecialPublicRPCMethodsRemainClosedEvenWithAnotherPath(t *testing.T) {
	for _, test := range []struct{ interfaceName, methodName string }{
		{"com.github.chenzm77.auth.api.IAuthService", "login"},
		{"com.github.chenzm77.auth.api.IAuthService", "refresh"},
		{"com.github.chenzm77.auth.api.IAuthService", "logout"},
		{"com.github.chenzm77.payment.api.IPaymentService", "handleAlipayNotify"},
	} {
		entry := publicQuery()
		entry.Route.HTTPMethod = "POST"
		entry.Route.InterfaceName, entry.Route.MethodName = test.interfaceName, test.methodName
		response := httptest.NewRecorder()
		request := jsonRequest("POST", entry.Route.Path, `{}`)
		request.AddCookie(&http.Cookie{Name: "refreshToken", Value: "test-refresh"})
		NewHandler(oneRoute{entry}, invokeFunc(func(context.Context, route.Entry, []any) (any, error) {
			t.Fatal("special route reached generic forwarding")
			return nil, nil
		}), nil, nil).ServeHTTP(response, request)
		if response.Code != http.StatusNotImplemented {
			t.Fatalf("%s: response = %d", test.methodName, response.Code)
		}
	}
}
