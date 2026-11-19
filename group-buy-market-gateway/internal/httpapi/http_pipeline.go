package httpapi

import (
	"fmt"
	"net/http"
)

func (r *Registry) bindHTTPPipeline(p *executionPlan) error {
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
	p.protocolPipeline = func(w http.ResponseWriter, req *routeRequest) {
		if failure := runRequestPlugins(p.behavior.beforeInvoke, req); failure != nil {
			p.reject(w, req.request, failure)
			return
		}
		proxy.serve(w, req, p.behavior)
	}
	return nil
}
