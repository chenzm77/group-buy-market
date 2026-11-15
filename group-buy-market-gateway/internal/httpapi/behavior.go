package httpapi

import (
	"context"
	"net/http"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/ratelimit"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

const authInterface = "com.github.chenzm77.auth.api.IAuthService"

// rpcMethodKey 不是另一张 URL 路由表：Route 先决定调用谁，再用此键选 HTTP 适配方案。
// 沿用“接口名 + 方法名”的绑定约定，URL 别名共享行为和额度。
// 各版本路由契约独立；专用 Cookie/表单语义若变化，需要显式扩展绑定和适配。
type rpcMethodKey struct {
	interfaceName string
	methodName    string
}

// routeBehaviors 按 RPC 接口名和方法名查找方案；未登记的接口使用默认方案。
type routeBehaviors map[rpcMethodKey]routeBehavior

// routeBehavior 定义接口的处理函数与策略，执行顺序由 handler 控制。
// 参数解析、成功/失败响应须显式配置；普通接口使用统一默认方案。
type routeBehavior struct {
	// 鉴权后补充 Caller 凭证（如 refreshToken）；nil 表示跳过。
	prepareCaller func(*http.Request, *auth.Caller) *requestFailure

	// 根据路由参数类型，将 HTTP 查询参数、JSON 或表单转为 RPC 参数列表。
	parseArguments func(*http.Request, []string) ([]any, error)

	// 将 RPC 成功结果转为待写回的 HTTP 响应，可准备 JSON、Cookie 或纯文本。
	buildSuccessResponse func(any) (response, error)

	// 将各阶段的失败信息转为待写回的 HTTP 错误响应。
	buildFailureResponse func(*requestFailure) response

	// 参数解析后、RPC 调用前执行的业务限流规则；nil 表示不限流。
	rateLimitRule *ratelimit.Rule

	// true 时为成功和失败响应设置 Cache-Control: no-store，禁止缓存。
	noStore bool
}

// reject 为所有阶段共用的失败出口：接口决定格式，阶段只补充 Retry-After 等信息。
func (b routeBehavior) reject(ctx context.Context, failure *requestFailure) *response {
	if failure == nil || ctx.Err() != nil {
		return nil
	}
	result := b.buildFailureResponse(failure)
	if result.headers == nil {
		result.headers = make(http.Header)
	}
	for name, values := range failure.headers {
		result.headers[name] = append([]string(nil), values...)
	}
	return &result
}

func (behaviors routeBehaviors) forRoute(resolvedRoute route.ResolvedRoute) routeBehavior {
	if behavior, found := behaviors[rpcMethodKey{resolvedRoute.Route.InterfaceName, resolvedRoute.Route.MethodName}]; found {
		return behavior
	}
	// 未登记的普通接口统一使用默认方案，不附加凭证处理、业务限流或禁止缓存策略。
	return routeBehavior{
		parseArguments:       requestArguments,
		buildSuccessResponse: jsonResponse,
		buildFailureResponse: jsonFailureResponse,
	}
}

// specialBehaviors 装配特殊接口的完整处理方案，创建 Handler 后只读。
func specialBehaviors(cookieSecure bool) routeBehaviors {
	issueTokens := func(value any) (response, error) {
		return authTokensResponse(value, cookieSecure)
	}

	logout := func(value any) (response, error) {
		return logoutResponse(value, cookieSecure)
	}

	return routeBehaviors{
		{authInterface, "sendVerifyCode"}: {
			parseArguments:       requestArguments,
			buildSuccessResponse: jsonResponse,
			buildFailureResponse: jsonFailureResponse,
			rateLimitRule: &ratelimit.Rule{
				Name:      "sms",
				Subject:   ratelimit.Phone,
				Algorithm: ratelimit.Cooldown,
				Window:    time.Minute,
				Limit:     1,
			},
		},
		{authInterface, "login"}: {
			parseArguments:       requestArguments,
			buildSuccessResponse: issueTokens,
			buildFailureResponse: jsonFailureResponse,
			noStore:              true,
			rateLimitRule: &ratelimit.Rule{
				Name:      "login",
				Subject:   ratelimit.Phone,
				Algorithm: ratelimit.SlidingWindow,
				Window:    time.Minute,
				Limit:     5,
			},
		},
		{authInterface, "refresh"}: {
			prepareCaller:        prepareRefresh,
			parseArguments:       requestArguments,
			buildSuccessResponse: issueTokens,
			buildFailureResponse: jsonFailureResponse,
			noStore:              true,
		},
		{authInterface, "logout"}: {
			prepareCaller:        prepareLogout,
			parseArguments:       requestArguments,
			buildSuccessResponse: logout,
			buildFailureResponse: jsonFailureResponse,
			noStore:              true,
		},
		{"com.github.chenzm77.order.api.IOrderService", "createOrder"}: {
			parseArguments:       requestArguments,
			buildSuccessResponse: jsonResponse,
			buildFailureResponse: jsonFailureResponse,
			rateLimitRule: &ratelimit.Rule{
				Name:      "order-create",
				Subject:   ratelimit.User,
				Algorithm: ratelimit.SlidingWindow,
				Window:    10 * time.Second,
				Limit:     3,
			},
		},
		{"com.github.chenzm77.payment.api.IPaymentService", "handleAlipayNotify"}: {
			parseArguments:       alipayNotifyArguments,
			buildSuccessResponse: alipaySuccessResponse,
			buildFailureResponse: alipayFailureResponse,
		},
	}
}
