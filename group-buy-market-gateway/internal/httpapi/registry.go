package httpapi

import (
	"encoding/json"
	"fmt"
	"net/http"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/ratelimit"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// pipelineBinder 校验后端配置，并给 plan.protocolPipeline 绑定该协议的请求处理函数。
type pipelineBinder func(*executionPlan) error
type requestPluginFactory func(json.RawMessage, route.Route) (requestPlugin, error)
type responsePluginFactory func(json.RawMessage) (responsePlugin, error)

// Registry 按路由声明中的名字注册适配器和各阶段可用的插件。
type Registry struct {
	rpcClient       RPCInvoker
	proxy           *HTTPProxy
	pipelineBinders map[string]pipelineBinder

	requestAdapters  map[string]requestAdapter
	responseAdapters map[string]responseAdapter
	errorAdapters    map[string]errorAdapter
	afterAuthorize   map[string]requestPluginFactory
	beforeInvoke     map[string]requestPluginFactory
	responsePlugins  map[string]responsePluginFactory
}

func NewRegistry(cookieSecure bool, limiter *ratelimit.Limiter, rpcClient RPCInvoker, proxy *HTTPProxy) *Registry {
	cookieAdapters := authCookieResponseAdapters{secure: cookieSecure}
	registry := &Registry{
		rpcClient: rpcClient,
		proxy:     proxy,
		requestAdapters: map[string]requestAdapter{
			"single-dto.v1":  singleDTORequestAdapter,
			"alipay-form.v1": alipayFormRequestAdapter,
		},
		responseAdapters: map[string]responseAdapter{
			"json.v1":               jsonResponseAdapter,
			"alipay-text.v1":        alipayTextResponseAdapter,
			"issue-auth-cookies.v1": cookieAdapters.issueAuthCookies,
			"clear-auth-cookies.v1": cookieAdapters.clearAuthCookies,
		},
		errorAdapters: map[string]errorAdapter{
			"json-error.v1":   jsonErrorAdapter,
			"alipay-error.v1": alipayErrorAdapter,
		},
		afterAuthorize: map[string]requestPluginFactory{}, // 仅注册必须早于参数解析的插件。
		beforeInvoke: map[string]requestPluginFactory{
			"attach-cookie-credentials.v1": compileAttachCookieCredentialsPlugin,
			"rate-limit.v1":                rateLimitPluginFactory(limiter),
		},
		responsePlugins: map[string]responsePluginFactory{
			"set-response-headers.v1": compileSetResponseHeadersPlugin,
		},
	}
	registry.pipelineBinders = map[string]pipelineBinder{
		"dubbo": registry.bindDubboPipeline,
		"http":  registry.bindHTTPPipeline,
	}
	return registry
}

// Compile 在发布快照前为一条路由装配插件和协议处理器。
func (registry *Registry) Compile(resolvedRoute route.ResolvedRoute) (http.Handler, error) {
	compiledBehavior, err := registry.compileBehavior(resolvedRoute.Route)
	if err != nil {
		return nil, err
	}

	plan := &executionPlan{resolved: resolvedRoute, behavior: compiledBehavior}

	pipelineBinder := registry.pipelineBinders[resolvedRoute.Route.Backend.Type]
	if pipelineBinder == nil {
		return nil, fmt.Errorf("未知后端协议 %s", resolvedRoute.Route.Backend.Type)
	}
	if err := pipelineBinder(plan); err != nil {
		return nil, err
	}

	return plan, nil
}

func (registry *Registry) compileBehavior(route route.Route) (compiledBehavior, error) {
	behavior := route.Behavior
	var compiledBehavior compiledBehavior

	switch route.Backend.Type {
	case "dubbo":
		compiledBehavior.requestAdapter = registry.requestAdapters[behavior.RequestAdapter]
		if compiledBehavior.requestAdapter == nil {
			return compiledBehavior, fmt.Errorf("未知 Dubbo 请求适配器: %s", behavior.RequestAdapter)
		}

		compiledBehavior.responseAdapter = registry.responseAdapters[behavior.ResponseAdapter]
		if compiledBehavior.responseAdapter == nil {
			return compiledBehavior, fmt.Errorf("未知 Dubbo 响应适配器: %s", behavior.ResponseAdapter)
		}

	case "http":
		// HTTPProxy 直接转发请求和上游响应。
		if behavior.RequestAdapter != "http-forward.v1" || behavior.ResponseAdapter != "http-forward.v1" {
			return compiledBehavior, fmt.Errorf("HTTP 后端必须使用 http-forward.v1")
		}
	}

	compiledBehavior.errorAdapter = registry.errorAdapters[behavior.ErrorAdapter]
	if compiledBehavior.errorAdapter == nil {
		return compiledBehavior, fmt.Errorf("未知错误适配器: %s", behavior.ErrorAdapter)
	}

	var err error

	compiledBehavior.afterAuthorize, err = compileRequestPlugins(behavior.AfterAuthorize, registry.afterAuthorize, route)
	if err != nil {
		return compiledBehavior, fmt.Errorf("afterAuthorize: %w", err)
	}

	compiledBehavior.beforeInvoke, err = compileRequestPlugins(behavior.BeforeInvoke, registry.beforeInvoke, route)
	if err != nil {
		return compiledBehavior, fmt.Errorf("beforeInvoke: %w", err)
	}

	compiledBehavior.responsePlugins, err = compileResponsePlugins(behavior.ResponsePlugins, registry.responsePlugins)
	if err != nil {
		return compiledBehavior, fmt.Errorf("responsePlugins: %w", err)
	}

	return compiledBehavior, nil
}

func compileRequestPlugins(components []route.Component, pluginFactories map[string]requestPluginFactory, route route.Route) ([]requestPlugin, error) {
	var plugins []requestPlugin
	for _, component := range components {
		factory := pluginFactories[component.Name]
		if factory == nil {
			return nil, fmt.Errorf("未知插件 %s", component.Name)
		}
		plugin, err := factory(component.Config, route)
		if err != nil {
			return nil, fmt.Errorf("%s: %w", component.Name, err)
		}
		plugins = append(plugins, plugin)
	}
	return plugins, nil
}

func compileResponsePlugins(components []route.Component, pluginFactories map[string]responsePluginFactory) ([]responsePlugin, error) {
	var plugins []responsePlugin
	for _, component := range components {
		factory := pluginFactories[component.Name]
		if factory == nil {
			return nil, fmt.Errorf("未知插件 %s", component.Name)
		}
		plugin, err := factory(component.Config)
		if err != nil {
			return nil, fmt.Errorf("%s: %w", component.Name, err)
		}
		plugins = append(plugins, plugin)
	}
	return plugins, nil
}
