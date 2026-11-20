package httpapi

import (
	"fmt"
	"net/http"
)

func (registry *Registry) bindHTTPPipeline(plan *executionPlan) error {
	route := plan.resolved.Route
	if route.Backend.HTTP == nil || route.Backend.Dubbo != nil {
		return fmt.Errorf("HTTP 配置缺失或混用协议")
	}
	if route.Backend.HTTP.Mode == "websocket" && route.HTTPMethod != http.MethodGet {
		return fmt.Errorf("WebSocket 入口必须使用 GET")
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
		proxy.serve(w, routeRequest, plan.behavior)
	}
	return nil
}
