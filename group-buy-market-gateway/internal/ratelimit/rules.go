// Package ratelimit 提供业务请求的准入限流，目前只为三个操作注册规则。
// 不做封号、IP 限制或业务成功次数统计。
package ratelimit

import (
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// Algorithm 表示如何计算额度，和“允许几次”的 limit 是两个独立概念。
// 例如 SlidingWindow 的 limit 也可以为 1，不能因此擅自换成 Cooldown。
type Algorithm string

const (
	Cooldown      Algorithm = "cooldown"       // 每次放行后，必须等待一个完整的冷却时长。
	SlidingWindow Algorithm = "sliding-window" // 最近一个时间窗口内，最多放行 limit 次。
)

// rule 只描述某个业务操作的规则，不执行 Redis 命令。
type rule struct {
	name      string        // 稳定的业务操作名；参与 key，HTTP 路径改名不影响额度。
	byPhone   bool          // 当前有两种主体：true 为 DTO 中的手机号，false 为可信 userId。
	algorithm Algorithm     // 显式选择算法，由 RedisStore 执行对应脚本。
	window    time.Duration // Cooldown 的冷却时长，或 SlidingWindow 的统计窗口。
	limit     int           // SlidingWindow 的次数上限；Cooldown 固定要求为 1。
}

// 按 RPC 接口和方法识别业务操作：HTTP 路径改名/增加别名也不能多领一份额度。
// 这里只集中声明本轮确定的三个初始规则，不引入规则引擎或动态配置体系。
func ruleFor(entry route.Entry) (rule, bool) {
	switch entry.Route.InterfaceName {
	case "com.github.chenzm77.auth.api.IAuthService":
		switch entry.Route.MethodName {
		case "sendVerifyCode":
			return rule{
				name: "sms", byPhone: true, algorithm: Cooldown,
				window: time.Minute, limit: 1,
			}, true
		case "login":
			return rule{
				name: "login", byPhone: true, algorithm: SlidingWindow,
				window: time.Minute, limit: 5,
			}, true
		}
	case "com.github.chenzm77.order.api.IOrderService":
		if entry.Route.MethodName == "createOrder" {
			return rule{
				name: "order-create", algorithm: SlidingWindow,
				window: 10 * time.Second, limit: 3,
			}, true
		}
	}
	return rule{}, false
}
