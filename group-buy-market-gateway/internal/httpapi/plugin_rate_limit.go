package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"log/slog"
	"net/http"
	"strconv"
	"strings"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/ratelimit"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// rate-limit.v1 将路由的限流配置绑定到共用的限流器。
func rateLimitPluginFactory(limiter *ratelimit.Limiter) requestPluginFactory {
	return func(rawConfig json.RawMessage, routeConfig route.Route) (requestPlugin, error) {
		var config struct {
			Name      string              `json:"name"`
			Subject   ratelimit.Subject   `json:"subject"`
			Algorithm ratelimit.Algorithm `json:"algorithm"`
			WindowMS  int                 `json:"windowMs"`
			Limit     int                 `json:"limit"`
		}
		if err := decodeConfig(rawConfig, &config); err != nil {
			return nil, err
		}
		if config.Name == "" || strings.ContainsAny(config.Name, ": \t\r\n") || config.WindowMS < 1 || config.WindowMS > 86400000 || config.Limit < 1 {
			return nil, fmt.Errorf("限流参数非法")
		}
		if config.Subject != ratelimit.User && config.Subject != ratelimit.Phone {
			return nil, fmt.Errorf("不支持的限流主体 %q", config.Subject)
		}
		if config.Subject == ratelimit.Phone && routeConfig.Backend.Type != "dubbo" {
			return nil, fmt.Errorf("手机号限流需要已解析的 Dubbo DTO")
		}
		if config.Subject == ratelimit.User && routeConfig.Access != route.Login && routeConfig.Access != route.Admin {
			return nil, fmt.Errorf("用户限流需要 LOGIN/ADMIN")
		}
		if config.Algorithm != ratelimit.SlidingWindow && (config.Algorithm != ratelimit.Cooldown || config.Limit != 1) {
			return nil, fmt.Errorf("限流算法或参数非法")
		}
		rule := &ratelimit.Rule{
			Name:      config.Name,
			Subject:   config.Subject,
			Algorithm: config.Algorithm,
			Window:    time.Duration(config.WindowMS) * time.Millisecond,
			Limit:     config.Limit,
		}
		return func(routeRequest *routeRequest) *requestFailure {
			var userID int64
			if routeRequest.session != nil {
				userID = routeRequest.session.UserID
			}
			return checkBusinessLimit(routeRequest.request.Context(), routeRequest.resolved, rule, userID, routeRequest.dubboArguments, limiter)
		}, nil
	}
}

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
