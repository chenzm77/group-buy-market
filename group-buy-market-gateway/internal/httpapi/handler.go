// Package httpapi 提供 HTTP 请求处理、身份前处理和 RPC 转发。
// 本文件串联请求主流程；behavior.go 装配特殊接口的处理函数，
// request_auth.go 处理本次请求的认证与鉴权，errors.go 分类错误，response.go 统一写回响应。
package httpapi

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

// RouteMatcher 是 HTTP 层需要的路由查询能力，启动时传入的实现是 *route.Router。
// Match 先定位服务并固定快照，返回的 VersionSelector 留待按需取得用户身份后继续选版。
type RouteMatcher interface {
	Match(method, path string) (route.VersionSelector, bool)
}

// RPCInvoker 是 HTTP 层需要的调用能力，启动时传入的实现是 *rpc.Client。
// 输入是已选定的路由和参数列表；返回下游业务数据或 error，由 HTTP 层组织响应。
// 这两个接口使 HTTP 测试能够直接提供路由或模拟 RPC 结果，无需启动 Nacos、Dubbo。
type RPCInvoker interface {
	Invoke(context.Context, route.ResolvedRoute, []any) (any, error)
}

// handler 持有共享依赖和只读处理方案，不保存任何单次请求的用户、参数或响应。
// 同一个 handler 会处理多个并发请求；本次请求的状态放在 ServeHTTP 的局部变量中。
type handler struct {
	router        RouteMatcher        // 匹配服务，提供默认/灰度版本的选择入口。
	rpcClient     RPCInvoker          // 按已选定的契约发起 RPC，内部复用 Dubbo 引用。
	authenticator *auth.Authenticator // 读取 Session 并执行身份判断，存储依赖在 auth 包内注入。
	limiter       *ratelimit.Limiter  // 根据规则判断是否放行，原子计数依赖在 ratelimit 包内注入。
	behaviors     routeBehaviors      // 只读方案表，自行处理专用方案查找和普通接口默认值。
}

// NewHandler 只装配，不处理请求。Cookie 安全策略来自部署配置，不信任客户端转发头。
// *handler 提供了 ServeHTTP 方法，因此满足标准库 http.Handler 接口。
// main 将它交给外层 OTel Handler 包装，再交给 http.Server；请求到来时才会调用 ServeHTTP。
func NewHandler(router RouteMatcher, rpcClient RPCInvoker, authenticator *auth.Authenticator, limiter *ratelimit.Limiter, cookieSecure bool) http.Handler {
	return &handler{router: router, rpcClient: rpcClient, authenticator: authenticator, limiter: limiter, behaviors: specialBehaviors(cookieSecure)}
}

// ServeHTTP 只负责选择路由/方案、执行流程、最终写回。
// 阅读顺序：匹配服务 -> 按需识别身份 -> 选版并取路由 -> 选择处理方案 -> execute -> 写回。
// Route 和处理方案每个请求只选一次，后续各阶段不会各自判断“是不是登录/支付宝”。
func (h *handler) ServeHTTP(w http.ResponseWriter, request *http.Request) {
	started := time.Now()

	// 这三个变量用于最后的完成日志，赋值本身不会向客户端发送状态或内容。
	// 未匹配时用固定的 unmatched，避免把任意外部路径记成日志/指标维度。
	status, size, path := http.StatusInternalServerError, 0, "unmatched"

	var serviceName, serviceVersion string
	// 一次请求只记一条完成摘要。不记录 RawQuery、Cookie、Header、参数或响应体。
	// defer 中的函数在 ServeHTTP 返回时执行，读取的是这些变量届时的值。
	// 显式传入 request.Context()，日志 Handler 才能取得本次请求的 trace/span 信息。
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

	// 1. 根据 HTTP 方法和路径定位服务；此时还没有选定具体版本。
	// selector 固定了这次使用的服务快照，后续查询身份期间的热更新不会影响它。
	selector, found := h.router.Match(request.Method, request.URL.Path)

	if !found {
		// 未找到路径归属，或目标服务尚未配置默认版本：直接 404，无需查 Session。
		status = http.StatusNotFound
		writeResponse(w, response{status: status})
		return
	}

	// 2. 创建本次请求独有的认证与鉴权对象；构造这里只保存依赖，还没有查询 Redis。
	// identify/authorize 共用一次识别结果，后面的鉴权可以复用灰度阶段查到的 Session。
	authentication := &requestAuth{request: request, authenticator: h.authenticator}

	// userID 的零值 0 用于匿名选版；Session 不存在/过期也按匿名处理。
	// selectionFailure 则表示凭证格式或身份读取故障，不能把故障当成匿名继续调用业务。
	var userID int64
	var selectionFailure *requestFailure

	// 有指定用户或非零比例的灰度规则时，选版才需要先识别用户。
	// 这里不检查目标接口的访问权限；权限属于选定版本，留给 execute 判断。
	if selector.NeedsIdentity() {
		// 灰度按 Cookie 中的身份选版，响应（包括 404）不能被共享缓存串给另一组用户。
		w.Header().Set("Cache-Control", "private, no-store")
		w.Header().Add("Vary", "Cookie")
		session, failure := authentication.identify()
		selectionFailure = failure
		if session != nil {
			userID = session.UserID
		}
	}

	// 3. 每次都调用 Select：命中灰度就选灰度版，其余选默认版，再查该版的具体路由。
	// ResolvedRoute 包含服务名、版本和 Route；选中版本缺少此接口时，found 为 false。
	resolvedRoute, found := selector.Select(userID)
	// 身份读取已经失败时，保留原失败原因，交给后面统一生成错误响应，不在这里返回 404。

	if !found && selectionFailure == nil {
		// 路径可以存在于这个服务的其他版本，但当前选中的版本没有：返回 404，不跨版回退。
		status = http.StatusNotFound
		serviceName, serviceVersion = resolvedRoute.ServiceName, resolvedRoute.ServiceVersion
		path = request.URL.Path
		writeResponse(w, response{status: status})
		return
	}

	path = request.URL.Path // 已经在归属表中匹配，仍是受控的固定路径。
	serviceName, serviceVersion = resolvedRoute.ServiceName, resolvedRoute.ServiceVersion
	if selectionFailure != nil {
		// 身份失败，尚未选中可调用版本。
		serviceVersion = ""
	}
	// 4. 外层 OTel Handler 已经创建 HTTP Span 并放入请求 Context；这里取出同一个 Span 补信息。
	// Span 记录本次请求的路径和目标服务；Labeler 将路径补给外层 HTTP 自动采集的指标。
	// 只使用已注册的固定路径作为维度，不把任意 URL/用户 ID 变成指标标签。
	span := trace.SpanFromContext(request.Context())

	span.SetName(request.Method + " " + path)

	span.SetAttributes(attribute.String("http.route", path),
		attribute.String("gateway.target.service", serviceName), attribute.String("gateway.target.version", serviceVersion))

	if labeler, ok := otelhttp.LabelerFromContext(request.Context()); ok {
		labeler.Add(attribute.String("http.route", path))
	}

	// 5. 方案表在 behavior.go 中按 RPC 接口名和方法名选取处理方案。
	// 特殊接口返回已登记的完整方案；未登记的普通接口使用统一的默认方案。
	// 例如登录响应需要签发 Cookie，支付宝通知需要表单解析和纯文本响应。
	behavior := h.behaviors.forRoute(resolvedRoute)

	var result *response
	if selectionFailure != nil {
		// 身份失败时，上面的 userID 仍为 0。仅借默认版查到的契约选择错误响应格式；
		// 若默认版没有该路由，方案表会使用通用格式。此分支不进入 execute、不发起 RPC。
		result = behavior.reject(request.Context(), selectionFailure)
	} else {
		result = h.execute(request, resolvedRoute, behavior, authentication)
	}

	if result == nil {
		// execute/reject 用 nil 表示应停止响应处理，而不是返回一个空的成功结果。
		// 当前用于请求取消，或 RPC 返回取消错误的情况。
		status = 499 // 仅日志：客户端取消；不向客户端新写一个 499 响应。
		return       // 请求取消，不再尝试写回。
	}
	// 6. result 是已准备好的状态、响应头和响应体；这里记录长度，再一次性提交给客户端。
	status, size = result.status, len(result.body)
	if behavior.noStore {
		// 登录、刷新、退出等接口，即使没有灰度规则，也需要禁止缓存成功或失败响应。
		if result.headers == nil {
			result.headers = make(http.Header)
		}
		result.headers.Set("Cache-Control", "no-store")
	}
	writeResponse(w, *result)
}

// execute 是固定顺序的请求主链路；特殊方案只提供各阶段的实现，不能跳过鉴权或限流。
// 所有阶段在内存中准备结果，只有 ServeHTTP 最后才真正提交 HTTP 响应。
// 任一阶段失败就提前返回；behavior.reject 按该接口的约定生成错误响应（见 behavior.go）。
func (h *handler) execute(request *http.Request, resolvedRoute route.ResolvedRoute, behavior routeBehavior, authentication *requestAuth) *response {
	ctx := request.Context()

	// 1. 按选定版本的 Access 检查是否允许访问：选入灰度不等于拥有该接口的权限。
	// 前面已识别身份就复用，否则在这里按需查询。得到的 Caller 用于后续限流和 RPC 传递。
	caller, failure := authentication.authorize(resolvedRoute.Route.Access)

	if failure != nil {
		if failure.status >= 500 {
			slog.WarnContext(ctx, "网关身份前处理不可用", "path", resolvedRoute.Route.Path, "errorCode", failure.code)
		}
		return behavior.reject(ctx, failure)
	}

	// 2. 特殊接口可补充 Caller 中的凭证，例如从 Cookie 提取刷新/退出所需的 token。
	// 这是函数类型的字段；nil 表示该接口没有这一步。原始凭证仍由下游 Auth 服务校验。
	if behavior.prepareCaller != nil {
		if failure := behavior.prepareCaller(request, &caller); failure != nil {
			return behavior.reject(ctx, failure)
		}
	}

	// 3. 把 HTTP 查询参数、JSON 或表单转成 RPC 参数列表 []any。
	// 参数类型来自选定版本的契约；普通解析见 request.go，支付宝专用解析见 alipay.go。
	arguments, err := behavior.parseArguments(request, resolvedRoute.Route.ParameterTypes)
	if err != nil {
		return behavior.reject(ctx, argumentFailure(err))
	}

	// 4. 根据可信 userID 或已解析参数中的手机号，执行该接口配置的限流规则。
	// 没有规则就直接通过；额度不足时会准备 429 和 Retry-After，RPC 不再执行。
	if failure := checkBusinessLimit(ctx, resolvedRoute, behavior.rateLimitRule, caller.UserID, arguments, h.limiter); failure != nil {
		return behavior.reject(ctx, failure)
	}
	if ctx.Err() != nil {
		// 发起 RPC 前再次检查请求是否已取消；通过 nil 通知 ServeHTTP 停止写回。
		return nil
	}

	// 5. WithCaller 返回携带 Caller 的派生 Context，保留原 Context 的取消信号和链路信息。
	// RPC 包从中取出身份，转换成 Dubbo attachment，再按 ResolvedRoute 发起调用。
	value, err := h.rpcClient.Invoke(auth.WithCaller(ctx, caller), resolvedRoute, arguments)
	if err != nil {
		// rpcFailure 在 errors.go 中区分业务异常、超时和通信错误；reject 再决定响应格式。
		return behavior.reject(ctx, rpcFailure(ctx, resolvedRoute, err))
	}

	// 6. 将 RPC 结果准备为 HTTP 响应：普通接口编码为 JSON，特殊接口可生成 Cookie 或纯文本。
	// 这里只构造 response，全部成功后交回 ServeHTTP 写出，避免响应准备到一半就发出成功状态。
	result, err := behavior.buildSuccessResponse(value)
	if err != nil {
		slog.ErrorContext(ctx, "网关响应编码失败", "path", resolvedRoute.Route.Path, "error", err)
		return behavior.reject(ctx, fail(http.StatusBadGateway, "INVALID_RPC_RESPONSE", "服务响应格式不支持"))
	}
	return &result
}
