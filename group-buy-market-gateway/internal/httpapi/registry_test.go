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
		{"unknown-protocol", func(routeConfig *route.Route) { routeConfig.Backend.Type = "grpc" }},
		{"unknown-request", func(routeConfig *route.Route) { routeConfig.Behavior.RequestAdapter = "missing.v1" }},
		{"unknown-response", func(routeConfig *route.Route) { routeConfig.Behavior.ResponseAdapter = "missing.v1" }},
		{"unknown-error", func(routeConfig *route.Route) { routeConfig.Behavior.ErrorAdapter = "missing.v1" }},
		{"unknown-component", func(routeConfig *route.Route) {
			routeConfig.Behavior.BeforeInvoke = []route.Component{component("missing.v1", `{}`)}
		}},
		{"invoke-plugin-in-after-authorize", func(routeConfig *route.Route) {
			routeConfig.Behavior.AfterAuthorize = []route.Component{component("attach-cookie-credentials.v1", `{"required":["refreshToken"]}`)}
		}},
		{"bad-limit", func(routeConfig *route.Route) {
			routeConfig.Behavior.BeforeInvoke = []route.Component{component("rate-limit.v1", `{"name":"x","subject":"phone","algorithm":"cooldown","windowMs":0,"limit":1}`)}
		}},
		{"user-limit-on-public-route", func(routeConfig *route.Route) {
			routeConfig.Behavior.BeforeInvoke = []route.Component{component("rate-limit.v1", `{"name":"x","subject":"user","algorithm":"cooldown","windowMs":100,"limit":1}`)}
		}},
		{"unknown-option", func(routeConfig *route.Route) {
			routeConfig.Behavior.ResponsePlugins = []route.Component{component("set-response-headers.v1", `{"set":{"X-Test":"ok"},"typo":true}`)}
		}},
		{"hop-header", func(routeConfig *route.Route) {
			routeConfig.Behavior.ResponsePlugins = []route.Component{component("set-response-headers.v1", `{"set":{"Content-Length":"100"}}`)}
		}},
	} {
		t.Run(tc.name, func(t *testing.T) {
			registry := NewRegistry(false, nil, nil, nil)
			resolvedRoute := publicQuery()
			tc.change(&resolvedRoute.Route)
			if _, err := registry.Compile(resolvedRoute); err == nil {
				t.Fatal("invalid plan accepted")
			}
		})
	}
	proxy := NewHTTPProxy(resolverFunc(nil))
	defer proxy.Close()
	registry := NewRegistry(false, nil, nil, proxy)
	resolvedRoute := httpRoute("stream")
	resolvedRoute.Route.Behavior.RequestAdapter = "single-dto.v1"
	if _, err := registry.Compile(resolvedRoute); err == nil {
		t.Fatal("HTTP accepted DTO codec")
	}
	resolvedRoute = httpRoute("websocket")
	resolvedRoute.Route.HTTPMethod = "POST"
	if _, err := registry.Compile(resolvedRoute); err == nil {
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
		resolvedRoute := publicQuery()
		resolvedRoute.Route.Behavior.BeforeInvoke = []route.Component{component("attach-cookie-credentials.v1", config)}
		if _, err := registry.Compile(resolvedRoute); err == nil {
			t.Errorf("accepted cookie credential config %s", config)
		}
	}
}

func TestAdaptersFollowDeclarationsRatherThanBusinessNames(t *testing.T) {
	resolvedRoute := alipayNotifyRoute()
	resolvedRoute.Route.Backend.Dubbo.InterfaceName = "example.AnotherCallback"
	resolvedRoute.Route.Backend.Dubbo.MethodName = "accept"
	args, err := routeArgumentsForTest(alipayFormRequest(resolvedRoute.Route.Path, "x=1"), resolvedRoute)
	if err != nil || args[0].(map[string]any)["params"].(map[string]any)["x"] != "1" {
		t.Fatal(args, err)
	}
	// 有相同业务名称但未声明适配器的路由，仍按普通 JSON 处理。
	resolvedRoute = alipayNotifyRoute()
	resolvedRoute.Route.Behavior = route.DefaultBehavior()
	if _, err = routeArgumentsForTest(alipayFormRequest(resolvedRoute.Route.Path, "x=1"), resolvedRoute); err == nil {
		t.Fatal("business name implicitly enabled adapter")
	}
}
func TestOrderedComponentsApplyToFailureWithoutRPC(t *testing.T) {
	resolvedRoute := publicQuery()
	resolvedRoute.Route.Access = route.Login
	resolvedRoute.Route.Behavior.ResponsePlugins = []route.Component{component("set-response-headers.v1", `{"set":{"X-Order":"first"}}`), component("set-response-headers.v1", `{"set":{"X-Order":"second"}}`)}
	handler := newSingleRouteHandler(t, resolvedRoute, nil, NewRegistry(false, nil, nil, nil))
	out := httptest.NewRecorder()
	handler.ServeHTTP(out, httptest.NewRequest(http.MethodGet, resolvedRoute.Route.Path, nil))
	if out.Code != 401 || out.Header().Get("X-Order") != "second" {
		t.Fatal(out.Code, out.Header())
	}
}
