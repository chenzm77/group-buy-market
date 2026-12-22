// Package ratelimit 提供业务请求的准入限流，规则由调用方传入。
// 准入时计数，不做封号或业务成功次数统计。
package ratelimit

import "time"

// Algorithm 表示如何计算额度，与“允许几次”的 Limit 是两个独立概念。
type Algorithm string

const (
	Cooldown      Algorithm = "cooldown"       // 每次放行后等待一个完整冷却时长。
	SlidingWindow Algorithm = "sliding-window" // 最近一个窗口内最多放行 Limit 次。
)

// Subject 明确表达额度归谁所有，不用 bool 隐含“不是手机号就是用户”。
type Subject string

const (
	IP     Subject = "ip"
	Route  Subject = "route"
	Header Subject = "header"
	Cookie Subject = "cookie"
	Query  Subject = "query"
	Field  Subject = "field"
	Phone  Subject = "phone"
	User   Subject = "user"
)

// Rule 只描述规则，不认识 HTTP 路由或 Dubbo 接口。
// 哪个接口使用哪条规则，统一在 httpapi/behavior.go 中装配。
type Rule struct {
	Name      string        // 稳定业务名；参与 Redis key，URL 改名不影响额度。
	Subject   Subject       // 手机号来自已解析 DTO，用户 ID 来自已认证身份。
	Algorithm Algorithm     // 显式选择算法，不通过 Limit 推断。
	Window    time.Duration // 冷却时长或滑动窗口时长。
	Limit     int           // 次数上限；Cooldown 固定要求为 1。
}
