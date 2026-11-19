package httpapi

import (
	"encoding/json"
	"fmt"
	"net/http"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/ratelimit"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// executorBinder 校验后端配置，并给 plan.execute 绑定该协议的请求处理函数。
type executorBinder func(*executionPlan) error
type requestPluginFactory func(json.RawMessage, route.Route) (requestPlugin, error)
type responsePluginFactory func(json.RawMessage) (responsePlugin, error)

// Registry 按路由声明中的名字注册适配器和各阶段可用的插件。
type Registry struct {
	rpcClient       RPCInvoker
	proxy           *HTTPProxy
	executorBinders map[string]executorBinder

	requestAdapters  map[string]requestAdapter
	responseAdapters map[string]responseAdapter
	errorAdapters    map[string]errorAdapter
	afterAuthorize   map[string]requestPluginFactory
	beforeInvoke     map[string]requestPluginFactory
	responsePlugins  map[string]responsePluginFactory
}

func NewRegistry(cookieSecure bool, limiter *ratelimit.Limiter, rpcClient RPCInvoker, proxy *HTTPProxy) *Registry {
	cookies := authCookieResponseAdapters{secure: cookieSecure}
	r := &Registry{
		rpcClient: rpcClient,
		proxy:     proxy,
		requestAdapters: map[string]requestAdapter{
			"single-dto.v1":  singleDTORequestAdapter,
			"alipay-form.v1": alipayFormRequestAdapter,
		},
		responseAdapters: map[string]responseAdapter{
			"json.v1":               jsonResponseAdapter,
			"alipay-text.v1":        alipayTextResponseAdapter,
			"issue-auth-cookies.v1": cookies.issueAuthCookies,
			"clear-auth-cookies.v1": cookies.clearAuthCookies,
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
	r.executorBinders = map[string]executorBinder{
		"dubbo": r.bindDubboExecutor,
		"http":  r.bindHTTPExecutor,
	}
	return r
}

// Compile 在发布快照前为一条路由装配插件和协议处理器。
func (r *Registry) Compile(resolved route.ResolvedRoute) (http.Handler, error) {
	behavior, err := r.compileBehavior(resolved.Route)
	if err != nil {
		return nil, err
	}

	plan := &executionPlan{resolved: resolved, behavior: behavior}

	bindExecutor := r.executorBinders[resolved.Route.Backend.Type]
	if bindExecutor == nil {
		return nil, fmt.Errorf("未知后端协议 %s", resolved.Route.Backend.Type)
	}
	if err := bindExecutor(plan); err != nil {
		return nil, err
	}

	return plan, nil
}

func (r *Registry) compileBehavior(rt route.Route) (compiledBehavior, error) {
	declared := rt.Behavior
	var compiled compiledBehavior

	switch rt.Backend.Type {
	case "dubbo":
		compiled.requestAdapter = r.requestAdapters[declared.RequestAdapter]
		if compiled.requestAdapter == nil {
			return compiled, fmt.Errorf("未知 Dubbo 请求适配器: %s", declared.RequestAdapter)
		}

		compiled.responseAdapter = r.responseAdapters[declared.ResponseAdapter]
		if compiled.responseAdapter == nil {
			return compiled, fmt.Errorf("未知 Dubbo 响应适配器: %s", declared.ResponseAdapter)
		}

	case "http":
		// HTTPProxy 直接转发请求和上游响应。
		if declared.RequestAdapter != "http-forward.v1" || declared.ResponseAdapter != "http-forward.v1" {
			return compiled, fmt.Errorf("HTTP 后端必须使用 http-forward.v1")
		}
	}

	compiled.errorAdapter = r.errorAdapters[declared.ErrorAdapter]
	if compiled.errorAdapter == nil {
		return compiled, fmt.Errorf("未知错误适配器: %s", declared.ErrorAdapter)
	}

	var err error

	compiled.afterAuthorize, err = compileRequestPlugins(declared.AfterAuthorize, r.afterAuthorize, rt)
	if err != nil {
		return compiled, fmt.Errorf("afterAuthorize: %w", err)
	}

	compiled.beforeInvoke, err = compileRequestPlugins(declared.BeforeInvoke, r.beforeInvoke, rt)
	if err != nil {
		return compiled, fmt.Errorf("beforeInvoke: %w", err)
	}

	compiled.responsePlugins, err = compileResponsePlugins(declared.ResponsePlugins, r.responsePlugins)
	if err != nil {
		return compiled, fmt.Errorf("responsePlugins: %w", err)
	}

	return compiled, nil
}

func compileRequestPlugins(declared []route.Component, factories map[string]requestPluginFactory, rt route.Route) ([]requestPlugin, error) {
	var plugins []requestPlugin
	for _, component := range declared {
		newPlugin := factories[component.Name]
		if newPlugin == nil {
			return nil, fmt.Errorf("未知插件 %s", component.Name)
		}
		plugin, err := newPlugin(component.Config, rt)
		if err != nil {
			return nil, fmt.Errorf("%s: %w", component.Name, err)
		}
		plugins = append(plugins, plugin)
	}
	return plugins, nil
}

func compileResponsePlugins(declared []route.Component, factories map[string]responsePluginFactory) ([]responsePlugin, error) {
	var plugins []responsePlugin
	for _, component := range declared {
		newPlugin := factories[component.Name]
		if newPlugin == nil {
			return nil, fmt.Errorf("未知插件 %s", component.Name)
		}
		plugin, err := newPlugin(component.Config)
		if err != nil {
			return nil, fmt.Errorf("%s: %w", component.Name, err)
		}
		plugins = append(plugins, plugin)
	}
	return plugins, nil
}

func (r *Registry) bindDubboExecutor(p *executionPlan) error {
	rt := p.resolved.Route
	if rt.Backend.Dubbo == nil || rt.Backend.HTTP != nil {
		return fmt.Errorf("Dubbo 配置缺失或混用协议")
	}
	rpcClient := r.rpcClient
	p.execute = func(w http.ResponseWriter, c *call) {
		p.serveDubbo(w, c, rpcClient)
	}
	return nil
}

func (r *Registry) bindHTTPExecutor(p *executionPlan) error {
	rt := p.resolved.Route
	if rt.Backend.HTTP == nil || rt.Backend.Dubbo != nil {
		return fmt.Errorf("HTTP 配置缺失或混用协议")
	}
	if rt.Backend.HTTP.Mode == "websocket" && rt.HTTPMethod != http.MethodGet {
		return fmt.Errorf("WebSocket 入口必须使用 GET")
	}
	proxy := r.proxy
	if proxy == nil || proxy.resolver == nil {
		return fmt.Errorf("HTTP 实例发现尚未配置")
	}
	if err := proxy.resolver.Prepare(p.resolved.ServiceName); err != nil {
		return fmt.Errorf("订阅 HTTP 服务 %s: %w", p.resolved.ServiceName, err)
	}
	p.execute = func(w http.ResponseWriter, c *call) {
		if failure := runRequestPlugins(p.behavior.beforeInvoke, c); failure != nil {
			p.reject(w, c.request, failure)
			return
		}
		proxy.serve(w, c, p.behavior)
	}
	return nil
}
