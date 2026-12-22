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
	Invoke(ctx context.Context, resolvedRoute route.ResolvedRoute, arguments []any, identity *auth.Identity, cookieSessionID, refreshToken string) (any, error)
}

func (registry *Registry) bindDubboPipeline(plan *executionPlan) error {
	route := plan.resolved.Route
	if route.Backend.Dubbo == nil || route.Backend.HTTP != nil {
		return fmt.Errorf("Dubbo 配置缺失或混用协议")
	}
	rpcClient := registry.rpcClient
	plan.protocolPipeline = func(w http.ResponseWriter, routeRequest *routeRequest) {
		plan.serveDubbo(w, routeRequest, rpcClient)
	}
	return nil
}

// Dubbo 通道保留完整响应模型；不把它强加给流式 HTTP 或 WebSocket。
func (plan *executionPlan) serveDubbo(w http.ResponseWriter, routeRequest *routeRequest, rpcClient RPCInvoker) {
	httpRequest, behavior := routeRequest.request, plan.behavior
	arguments, err := behavior.requestAdapter(httpRequest, plan.resolved.Route.Backend.Dubbo.ParameterTypes)
	if err != nil {
		plan.reject(w, httpRequest, argumentFailure(err))
		return
	}
	routeRequest.dubboArguments = arguments
	if failure := runRequestPlugins(behavior.beforeInvoke, routeRequest); failure != nil {
		plan.reject(w, httpRequest, failure)
		return
	}
	if httpRequest.Context().Err() != nil {
		return
	}
	if rpcClient == nil {
		plan.reject(w, httpRequest, fail(503, "RPC_UNAVAILABLE", "调用服务不可用"))
		return
	}
	rpcResult, err := rpcClient.Invoke(httpRequest.Context(), routeRequest.resolved, routeRequest.dubboArguments, routeRequest.identity, routeRequest.cookieSessionID, routeRequest.refreshToken)
	if err != nil {
		plan.reject(w, httpRequest, rpcFailure(httpRequest.Context(), plan.resolved, err))
		return
	}
	result, err := behavior.responseAdapter(rpcResult)
	if err != nil {
		slog.ErrorContext(httpRequest.Context(), "网关响应编码失败", "path", plan.resolved.Route.Path, "error", err)
		plan.reject(w, httpRequest, fail(502, "INVALID_RPC_RESPONSE", "服务响应格式不支持"))
		return
	}
	if result.headers == nil {
		result.headers = make(http.Header)
	}
	behavior.applyResponsePlugins(result.headers)
	writeResponse(w, result)
}
