package server

import (
	"net/http"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/ratelimit"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

const authInterface = "com.github.chenzm77.auth.api.IAuthService"

// rpcMethod 不是另一张 URL 路由表：Route 先决定调用谁，再用此键选 HTTP 适配方案。
// 沿用“接口名 + 方法名”的绑定约定，URL 别名共享行为和额度。
// 目前各 group/version 共享同一 HTTP 契约；将来出现不兼容版本时，要显式扩展此键。
type rpcMethod struct {
	interfaceName string
	methodName    string
}

// routeBehavior 只列出一个接口在哪些阶段偏离默认流程，不控制阶段的执行顺序。
// 没有填写的阶段会复用默认实现，普通接口不必登记。不是动态插件或配置表达式。
type routeBehavior struct {
	prepare   func(*http.Request, *auth.Caller) *requestFailure // 额外凭证提取；不取代通用鉴权
	arguments func(*http.Request, []string) ([]any, error)      // HTTP 参数 -> RPC 参数列表
	success   func(any) (response, error)                       // RPC 结果 -> 待写回响应
	failure   func(*requestFailure) response                    // 各阶段失败 -> 待写回响应
	limit     *ratelimit.Rule                                   // nil 表示不做业务频控
	noStore   bool                                              // 成功和失败都禁止缓存
}

// specialBehaviors 是特殊接口的唯一装配入口。阅读这一处即可知道一个接口的完整差异。
// 返回的表只在创建 Handler 时构造，处理请求时只读；各函数的工作数据必须是请求局部变量。
func specialBehaviors(cookieSecure bool) map[rpcMethod]routeBehavior {
	issueTokens := func(value any) (response, error) { return authTokensResponse(value, cookieSecure) }
	logout := func(value any) (response, error) { return logoutResponse(value, cookieSecure) }
	return map[rpcMethod]routeBehavior{
		{authInterface, "sendVerifyCode"}: {
			limit: &ratelimit.Rule{
				Name: "sms", Subject: ratelimit.Phone,
				Algorithm: ratelimit.Cooldown, Window: time.Minute, Limit: 1,
			},
		},
		{authInterface, "login"}: {
			success: issueTokens,
			noStore: true,
			limit: &ratelimit.Rule{
				Name: "login", Subject: ratelimit.Phone,
				Algorithm: ratelimit.SlidingWindow, Window: time.Minute, Limit: 5,
			},
		},
		{authInterface, "refresh"}: {
			prepare: prepareRefresh,
			success: issueTokens,
			noStore: true,
		},
		{authInterface, "logout"}: {
			prepare: prepareLogout,
			success: logout,
			noStore: true,
		},
		{"com.github.chenzm77.order.api.IOrderService", "createOrder"}: {
			limit: &ratelimit.Rule{
				Name: "order-create", Subject: ratelimit.User,
				Algorithm: ratelimit.SlidingWindow, Window: 10 * time.Second, Limit: 3,
			},
		},
		{"com.github.chenzm77.payment.api.IPaymentService", "handleAlipayNotify"}: {
			arguments: alipayNotifyArguments,
			success:   alipaySuccessResponse,
			failure:   alipayFailureResponse,
		},
	}
}

func (h *handler) behaviorFor(entry route.Entry) routeBehavior {
	behavior := h.behaviors[rpcMethod{entry.Route.InterfaceName, entry.Route.MethodName}]
	if behavior.arguments == nil {
		behavior.arguments = requestArguments
	}
	if behavior.success == nil {
		behavior.success = jsonResponse
	}
	if behavior.failure == nil {
		behavior.failure = jsonFailureResponse
	}
	return behavior
}
