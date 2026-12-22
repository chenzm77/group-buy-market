package httpapi

import (
	"fmt"
	"net/http"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

func (registry *Registry) bindHTTPPipeline(plan *executionPlan) error {
	contract := plan.resolved.Route
	if contract.Backend.HTTP == nil || contract.Backend.Dubbo != nil {
		return fmt.Errorf("HTTP 配置缺失或混用协议")
	}
	if contract.Backend.HTTP.Mode == "websocket" && contract.HTTPMethod != http.MethodGet {
		return fmt.Errorf("WebSocket 入口必须使用 GET")
	}
	rewrite, err := route.CompileRewrite(contract)
	if err != nil {
		return err
	}
	proxy := registry.proxy
	if proxy == nil || proxy.resolver == nil {
		return fmt.Errorf("HTTP 实例发现尚未配置")
	}
	if err := proxy.resolver.Prepare(plan.resolved.ServiceName); err != nil {
		return fmt.Errorf("订阅 HTTP 服务 %s: %w", plan.resolved.ServiceName, err)
	}
	plan.protocolPipeline = func(w http.ResponseWriter, routeRequest *routeRequest) {
		if failure := runRequestPlugins(plan.behavior.beforeInvoke, routeRequest); failure != nil {
			plan.reject(w, routeRequest.request, failure)
			return
		}
		proxy.serve(w, routeRequest, plan.behavior, rewrite)
	}
	return nil
}
