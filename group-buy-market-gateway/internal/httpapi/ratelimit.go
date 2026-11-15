package httpapi

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"strconv"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/ratelimit"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// checkBusinessLimit 只判断是否准入，不读 Cookie、Body 或 Dubbo attachment，不写响应。
// userID 来自认证结果，arguments 复用参数阶段的解析结果；规则由接口处理方案提供。
func checkBusinessLimit(ctx context.Context, resolvedRoute route.ResolvedRoute, rule *ratelimit.Rule, userID int64, arguments []any, limiter *ratelimit.Limiter) *requestFailure {
	decision, err := limiter.Allow(ctx, rule, userID, arguments)
	if err != nil {
		switch {
		case errors.Is(err, ratelimit.ErrInvalidPhone):
			return fail(http.StatusBadRequest, "INVALID_ARGUMENT", "手机号格式不正确")
		case errors.Is(err, ratelimit.ErrMissingIdentity):
			return fail(http.StatusUnauthorized, "UNAUTHENTICATED", "未登录或登录已过期")
		default:
			slog.WarnContext(ctx, "网关业务限流不可用", "path", resolvedRoute.Route.Path)
			return fail(http.StatusServiceUnavailable, "RATE_LIMIT_UNAVAILABLE", "服务暂不可用，请稍后重试")
		}
	}
	if decision.Allowed {
		return nil
	}
	// Retry-After 向上取整；响应格式仍由接口处理方案决定，不能在此固定写 JSON。
	seconds := max(int64(1), int64((decision.RetryAfter+time.Second-1)/time.Second))
	failure := fail(http.StatusTooManyRequests, "BUSINESS_RATE_LIMITED", "操作太频繁，请稍后重试")
	failure.headers = http.Header{
		"Retry-After":   {strconv.FormatInt(seconds, 10)},
		"Cache-Control": {"no-store"},
	}
	return failure
}
