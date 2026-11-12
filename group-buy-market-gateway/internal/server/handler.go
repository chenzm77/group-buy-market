package server

import (
	"context"
	"log/slog"
	"net/http"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/ratelimit"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
	"go.opentelemetry.io/contrib/instrumentation/net/http/otelhttp"
	"go.opentelemetry.io/otel/attribute"
	"go.opentelemetry.io/otel/trace"
)

// RouteMatcher / Invoker 是主流程所需能力；不要求使用者理解 Nacos 或 Dubbo SDK。
type RouteMatcher interface {
	Match(method, path string) (route.Match, bool)
}

type Invoker interface {
	Invoke(context.Context, route.Entry, []any) (any, error)
}

// handler 持有共享依赖和只读处理方案，不保存任何单次请求的用户、参数或响应。
type handler struct {
	routes     RouteMatcher
	invoker    Invoker
	identities *auth.Authenticator
	limits     *ratelimit.Limiter
	behaviors  map[rpcMethod]routeBehavior
}

// NewHandler 只装配，不处理请求。Cookie 安全策略来自部署配置，不信任客户端转发头。
func NewHandler(routes RouteMatcher, invoker Invoker, identities *auth.Authenticator, limits *ratelimit.Limiter, cookieSecure bool) http.Handler {
	return &handler{routes: routes, invoker: invoker, identities: identities, limits: limits, behaviors: specialBehaviors(cookieSecure)}
}

// ServeHTTP 只负责选择路由/方案、执行流程、最终写回。
// Route 和处理方案每个请求只选一次，后续各阶段不会各自判断“是不是登录/支付宝”。
func (h *handler) ServeHTTP(w http.ResponseWriter, request *http.Request) {
	started := time.Now()
	status, size, path := http.StatusInternalServerError, 0, "unmatched"
	var serviceName, serviceVersion string
	// 一次请求只记一条完成摘要。不记录 RawQuery、Cookie、Header、参数或响应体。
	defer func() {
		level := slog.LevelInfo
		if status >= 500 {
			level = slog.LevelWarn
		} else if status >= 400 {
			level = slog.LevelDebug
		}
		slog.Log(request.Context(), level, "网关请求处理完成", "event", "gateway.request.completed",
			"httpMethod", request.Method, "path", path, "status", status,
			"targetService", serviceName, "targetVersion", serviceVersion,
			"durationMs", float64(time.Since(started).Microseconds())/1000, "responseBytes", size)
	}()
	matched, found := h.routes.Match(request.Method, request.URL.Path)
	if !found {
		status = http.StatusNotFound
		writeResponse(w, response{status: status})
		return
	}
	identity := &requestIdentity{request: request, identities: h.identities}
	var userID int64
	var selectionFailure *requestFailure
	if matched.NeedsIdentity() {
		// 灰度按 Cookie 中的身份选版，响应（包括 404）不能被共享缓存串给另一组用户。
		w.Header().Set("Cache-Control", "private, no-store")
		w.Header().Add("Vary", "Cookie")
		session, failure := identity.identify()
		selectionFailure = failure
		if session != nil {
			userID = session.UserID
		}
	}
	entry, found := matched.Select(userID)
	if !found && selectionFailure == nil {
		status = http.StatusNotFound
		serviceName, serviceVersion = entry.ServiceName, entry.ServiceVersion
		path = request.URL.Path
		writeResponse(w, response{status: status})
		return
	}
	path = request.URL.Path // 已经在归属表中匹配，仍是受控的固定路径。
	serviceName, serviceVersion = entry.ServiceName, entry.ServiceVersion
	if selectionFailure != nil {
		// 身份失败，尚未选中可调用版本。
		serviceVersion = ""
	}
	// 只使用已注册的固定路径作为维度，不把任意 URL/用户 ID 变成指标标签。
	span := trace.SpanFromContext(request.Context())
	span.SetName(request.Method + " " + path)
	span.SetAttributes(attribute.String("http.route", path),
		attribute.String("gateway.target.service", serviceName), attribute.String("gateway.target.version", serviceVersion))
	if labeler, ok := otelhttp.LabelerFromContext(request.Context()); ok {
		labeler.Add(attribute.String("http.route", path))
	}
	behavior := h.behaviorFor(entry)
	var result *response
	if selectionFailure != nil {
		// 身份失败时，仅借默认契约选择错误响应格式（例如支付宝纯文本），不会发起 RPC。
		result = behavior.reject(request.Context(), selectionFailure)
	} else {
		result = h.execute(request, entry, behavior, identity)
	}
	if result == nil {
		status = 499 // 仅日志：客户端取消；不向客户端新写一个 499 响应。
		return       // 请求取消，不再尝试写回。
	}
	status, size = result.status, len(result.body)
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
func (h *handler) execute(request *http.Request, entry route.Entry, behavior routeBehavior, identity *requestIdentity) *response {
	ctx := request.Context()
	caller, failure := identity.authorize(entry.Route.Access)
	if failure != nil {
		if failure.status >= 500 {
			slog.WarnContext(ctx, "网关身份前处理不可用", "path", entry.Route.Path, "errorCode", failure.code)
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
		slog.ErrorContext(ctx, "网关响应编码失败", "path", entry.Route.Path, "error", err)
		return behavior.reject(ctx, fail(http.StatusBadGateway, "INVALID_RPC_RESPONSE", "服务响应格式不支持"))
	}
	return &result
}
