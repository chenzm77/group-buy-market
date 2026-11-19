package httpapi

import (
	"context"
	"fmt"
	"log/slog"
	"net/http"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// RPCInvoker 由 rpc.Client 实现，负责已经选定版本的 Dubbo 调用。
type RPCInvoker interface {
	Invoke(context.Context, route.ResolvedRoute, []any) (any, error)
}

// Dubbo 通道保留完整响应模型；不把它强加给流式 HTTP 或 WebSocket。
func (p *executionPlan) serveDubbo(w http.ResponseWriter, c *call, rpcClient RPCInvoker) {
	r, b := c.request, p.behavior
	arguments, err := b.parseArguments(r, p.resolved.Route.Backend.Dubbo.ParameterTypes)
	if err != nil {
		p.reject(w, r, argumentFailure(err))
		return
	}
	c.arguments = arguments
	if failure := steps(b.beforeInvoke, c); failure != nil {
		p.reject(w, r, failure)
		return
	}
	if r.Context().Err() != nil {
		return
	}
	if rpcClient == nil {
		p.reject(w, r, fail(503, "RPC_UNAVAILABLE", "调用服务不可用"))
		return
	}
	value, err := rpcClient.Invoke(auth.WithCaller(r.Context(), c.caller), p.resolved, arguments)
	if err != nil {
		p.reject(w, r, rpcFailure(r.Context(), p.resolved, err))
		return
	}
	result, err := b.buildSuccessResponse(value)
	if err != nil {
		slog.ErrorContext(r.Context(), "网关响应编码失败", "path", p.resolved.Route.Path, "error", err)
		p.reject(w, r, fail(502, "INVALID_RPC_RESPONSE", "服务响应格式不支持"))
		return
	}
	if result.headers == nil {
		result.headers = make(http.Header)
	}
	b.headers(result.headers)
	writeResponse(w, result)
}

func (r *Registry) compileDubbo(p *executionPlan) error {
	rt := p.resolved.Route
	if rt.Backend.Dubbo == nil || rt.Backend.HTTP != nil {
		return fmt.Errorf("Dubbo 配置缺失或混用协议")
	}
	p.behavior.parseArguments = r.requests[rt.Behavior.RequestAdapter]
	p.behavior.buildSuccessResponse = r.responses[rt.Behavior.ResponseAdapter]
	if p.behavior.parseArguments == nil || p.behavior.buildSuccessResponse == nil {
		return fmt.Errorf("未知 Dubbo 请求或响应适配器")
	}
	rpcClient := r.rpcClient
	p.execute = func(w http.ResponseWriter, c *call) {
		p.serveDubbo(w, c, rpcClient)
	}
	return nil
}
