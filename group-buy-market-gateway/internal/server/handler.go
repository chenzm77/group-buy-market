package server

import (
	"context"
	"log/slog"
	"net/http"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/ratelimit"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// RouteLookup / Invoker 是主流程所需能力；不要求使用者理解 Nacos 或 Dubbo SDK。
type RouteLookup interface {
	Lookup(method, path string) (route.Entry, bool)
}

type Invoker interface {
	Invoke(context.Context, route.Entry, []any) (any, error)
}

// handler 持有共享依赖和只读处理方案，不保存任何单次请求的用户、参数或响应。
type handler struct {
	routes     RouteLookup
	invoker    Invoker
	identities *auth.Authenticator
	limits     *ratelimit.Limiter
	behaviors  map[rpcMethod]routeBehavior
}

// NewHandler 只装配，不处理请求。Cookie 安全策略来自部署配置，不信任客户端转发头。
func NewHandler(routes RouteLookup, invoker Invoker, identities *auth.Authenticator, limits *ratelimit.Limiter, cookieSecure bool) http.Handler {
	return &handler{routes: routes, invoker: invoker, identities: identities, limits: limits, behaviors: specialBehaviors(cookieSecure)}
}

// ServeHTTP 只负责选择路由/方案、执行流程、最终写回。
// Route 和处理方案每个请求只选一次，后续各阶段不会各自判断“是不是登录/支付宝”。
func (h *handler) ServeHTTP(w http.ResponseWriter, request *http.Request) {
	entry, found := h.routes.Lookup(request.Method, request.URL.Path)
	if !found {
		writeResponse(w, response{status: http.StatusNotFound}) // 保持未注册路由的空 404。
		return
	}
	behavior := h.behaviorFor(entry)
	result := h.execute(request, entry, behavior)
	if result == nil {
		return // 请求取消，不再尝试写回。
	}
	if behavior.noStore {
		if result.headers == nil {
			result.headers = make(http.Header)
		}
		result.headers.Set("Cache-Control", "no-store")
	}
	writeResponse(w, *result)
}

// execute 是固定顺序的请求主链路；特殊方案只提供各阶段的实现，不能跳过鉴权或限流。
// 所有阶段在内存中准备结果，只有 ServeHTTP 最后才真正提交 HTTP 响应。
func (h *handler) execute(request *http.Request, entry route.Entry, behavior routeBehavior) *response {
	ctx := request.Context()
	caller, failure := authenticate(request, entry.Route.Access, h.identities)
	if failure != nil {
		if failure.status >= 500 {
			slog.Warn("网关身份前处理不可用", "path", entry.Route.Path, "code", failure.code)
		}
		return behavior.reject(ctx, failure)
	}
	if behavior.prepare != nil {
		if failure := behavior.prepare(request, &caller); failure != nil {
			return behavior.reject(ctx, failure)
		}
	}
	arguments, err := behavior.arguments(request, entry.Route.ParameterTypes)
	if err != nil {
		return behavior.reject(ctx, argumentFailure(err))
	}
	if failure := checkBusinessLimit(ctx, entry, behavior.limit, caller.UserID, arguments, h.limits); failure != nil {
		return behavior.reject(ctx, failure)
	}
	if ctx.Err() != nil {
		return nil
	}
	// 通过 Context 交给 Invoker 的仍是身份结构体；RPC 包负责转换为 SDK attachment。
	value, err := h.invoker.Invoke(auth.WithCaller(ctx, caller), entry, arguments)
	if err != nil {
		return behavior.reject(ctx, rpcFailure(ctx, entry, err))
	}
	result, err := behavior.success(value)
	if err != nil {
		slog.Error("网关响应编码失败", "path", entry.Route.Path, "error", err)
		return behavior.reject(ctx, fail(http.StatusBadGateway, "INVALID_RPC_RESPONSE", "服务响应格式不支持"))
	}
	return &result
}
