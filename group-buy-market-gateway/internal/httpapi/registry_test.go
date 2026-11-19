package httpapi

import (
	"net/http"
	"net/http/httptest"
	"testing"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

func TestCompileRejectsUnknownAndIncompatibleComponents(t *testing.T) {
	for _, tc := range []struct {
		name   string
		change func(*route.Route)
	}{
		{"unknown-protocol", func(r *route.Route) { r.Backend.Type = "grpc" }},
		{"unknown-request", func(r *route.Route) { r.Behavior.RequestAdapter = "missing.v1" }},
		{"unknown-response", func(r *route.Route) { r.Behavior.ResponseAdapter = "missing.v1" }},
		{"unknown-error", func(r *route.Route) { r.Behavior.ErrorAdapter = "missing.v1" }},
		{"unknown-component", func(r *route.Route) { r.Behavior.BeforeInvoke = []route.Component{component("missing.v1", `{}`)} }},
		{"invoke-plugin-in-after-authorize", func(r *route.Route) {
			r.Behavior.AfterAuthorize = []route.Component{component("attach-cookie-credentials.v1", `{"required":["refreshToken"]}`)}
		}},
		{"bad-limit", func(r *route.Route) {
			r.Behavior.BeforeInvoke = []route.Component{component("rate-limit.v1", `{"name":"x","subject":"phone","algorithm":"cooldown","windowMs":0,"limit":1}`)}
		}},
		{"user-limit-on-public-route", func(r *route.Route) {
			r.Behavior.BeforeInvoke = []route.Component{component("rate-limit.v1", `{"name":"x","subject":"user","algorithm":"cooldown","windowMs":100,"limit":1}`)}
		}},
		{"unknown-option", func(r *route.Route) {
			r.Behavior.ResponsePlugins = []route.Component{component("set-response-headers.v1", `{"set":{"X-Test":"ok"},"typo":true}`)}
		}},
		{"hop-header", func(r *route.Route) {
			r.Behavior.ResponsePlugins = []route.Component{component("set-response-headers.v1", `{"set":{"Content-Length":"100"}}`)}
		}},
	} {
		t.Run(tc.name, func(t *testing.T) {
			registry := NewRegistry(false, nil, nil, nil)
			rt := publicQuery()
			tc.change(&rt.Route)
			if _, err := registry.Compile(rt); err == nil {
				t.Fatal("invalid plan accepted")
			}
		})
	}
	proxy := NewHTTPProxy(resolverFunc(nil))
	defer proxy.Close()
	registry := NewRegistry(false, nil, nil, proxy)
	rt := httpRoute("stream")
	rt.Route.Behavior.RequestAdapter = "single-dto.v1"
	if _, err := registry.Compile(rt); err == nil {
		t.Fatal("HTTP accepted DTO codec")
	}
	rt = httpRoute("websocket")
	rt.Route.HTTPMethod = "POST"
	if _, err := registry.Compile(rt); err == nil {
		t.Fatal("POST websocket accepted")
	}
}

func TestPluginNamesBelongToOneStage(t *testing.T) {
	registry := NewRegistry(false, nil, nil, nil)
	for name := range registry.afterAuthorize {
		if registry.beforeInvoke[name] != nil || registry.responsePlugins[name] != nil {
			t.Errorf("afterAuthorize plugin %q belongs to multiple stages", name)
		}
	}
	for name := range registry.beforeInvoke {
		if registry.responsePlugins[name] != nil {
			t.Errorf("beforeInvoke plugin %q belongs to multiple stages", name)
		}
	}
}

func TestAttachCookieCredentialsRejectsInvalidDeclarations(t *testing.T) {
	registry := NewRegistry(false, nil, nil, nil)
	for _, config := range []string{
		`{}`,
		`{"required":["role"]}`,
		`{"optional":["sessionId","sessionId"]}`,
		`{"required":["refreshToken"],"optional":["refreshToken"]}`,
		`{"required":"sessionId"}`,
	} {
		resolved := publicQuery()
		resolved.Route.Behavior.BeforeInvoke = []route.Component{component("attach-cookie-credentials.v1", config)}
		if _, err := registry.Compile(resolved); err == nil {
			t.Errorf("accepted cookie credential config %s", config)
		}
	}
}

func TestAdaptersFollowDeclarationsRatherThanBusinessNames(t *testing.T) {
	rt := alipayNotifyRoute()
	rt.Route.Backend.Dubbo.InterfaceName = "example.AnotherCallback"
	rt.Route.Backend.Dubbo.MethodName = "accept"
	args, err := routeArgumentsForTest(alipayFormRequest(rt.Route.Path, "x=1"), rt)
	if err != nil || args[0].(map[string]any)["params"].(map[string]any)["x"] != "1" {
		t.Fatal(args, err)
	}
	// 有相同业务名称但未声明适配器的路由，仍按普通 JSON 处理。
	rt = alipayNotifyRoute()
	rt.Route.Behavior = route.DefaultBehavior()
	if _, err = routeArgumentsForTest(alipayFormRequest(rt.Route.Path, "x=1"), rt); err == nil {
		t.Fatal("business name implicitly enabled adapter")
	}
}
func TestOrderedComponentsApplyToFailureWithoutRPC(t *testing.T) {
	rt := publicQuery()
	rt.Route.Access = route.Login
	rt.Route.Behavior.ResponsePlugins = []route.Component{component("set-response-headers.v1", `{"set":{"X-Order":"first"}}`), component("set-response-headers.v1", `{"set":{"X-Order":"second"}}`)}
	h := newSingleRouteHandler(t, rt, nil, NewRegistry(false, nil, nil, nil))
	out := httptest.NewRecorder()
	h.ServeHTTP(out, httptest.NewRequest(http.MethodGet, rt.Route.Path, nil))
	if out.Code != 401 || out.Header().Get("X-Order") != "second" {
		t.Fatal(out.Code, out.Header())
	}
}
