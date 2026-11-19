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
	Invoke(ctx context.Context, resolved route.ResolvedRoute, arguments []any, session *auth.Session, cookieSessionID, refreshToken string) (any, error)
}

func (r *Registry) bindDubboPipeline(p *executionPlan) error {
	rt := p.resolved.Route
	if rt.Backend.Dubbo == nil || rt.Backend.HTTP != nil {
		return fmt.Errorf("Dubbo 配置缺失或混用协议")
	}
	rpcClient := r.rpcClient
	p.protocolPipeline = func(w http.ResponseWriter, req *routeRequest) {
		p.serveDubbo(w, req, rpcClient)
	}
	return nil
}

// Dubbo 通道保留完整响应模型；不把它强加给流式 HTTP 或 WebSocket。
func (p *executionPlan) serveDubbo(w http.ResponseWriter, req *routeRequest, rpcClient RPCInvoker) {
	r, b := req.request, p.behavior
	arguments, err := b.requestAdapter(r, p.resolved.Route.Backend.Dubbo.ParameterTypes)
	if err != nil {
		p.reject(w, r, argumentFailure(err))
		return
	}
	req.dubboArguments = arguments
	if failure := runRequestPlugins(b.beforeInvoke, req); failure != nil {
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
	value, err := rpcClient.Invoke(r.Context(), req.resolved, req.dubboArguments, req.session, req.cookieSessionID, req.refreshToken)
	if err != nil {
		p.reject(w, r, rpcFailure(r.Context(), p.resolved, err))
		return
	}
	result, err := b.responseAdapter(value)
	if err != nil {
		slog.ErrorContext(r.Context(), "网关响应编码失败", "path", p.resolved.Route.Path, "error", err)
		p.reject(w, r, fail(502, "INVALID_RPC_RESPONSE", "服务响应格式不支持"))
		return
	}
	if result.headers == nil {
		result.headers = make(http.Header)
	}
	b.applyResponsePlugins(result.headers)
	writeResponse(w, result)
}
