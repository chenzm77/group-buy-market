package httpapi

import (
	"encoding/json"
	"errors"
	"fmt"
	"log/slog"
	"net/http"
	"net/url"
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
			Field     string              `json:"field"`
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
		switch config.Subject {
		case ratelimit.User, ratelimit.Phone, ratelimit.IP, ratelimit.Route:
			if config.Field != "" {
				return nil, fmt.Errorf("该限流主体无需 field")
			}
		case ratelimit.Header, ratelimit.Cookie, ratelimit.Query, ratelimit.Field:
			if !route.ValidFieldName(config.Field) {
				return nil, fmt.Errorf("该限流主体需要合法的 field")
			}
			if config.Subject == ratelimit.Field && routeConfig.Backend.Dubbo == nil {
				return nil, fmt.Errorf("field 只读取已解析的 Dubbo DTO")
			}
		default:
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
			ctx := routeRequest.request.Context()
			var result ratelimit.Decision
			var err error
			if rule.Subject == ratelimit.User || rule.Subject == ratelimit.Phone {
				var id int64
				if routeRequest.identity != nil {
					id = routeRequest.identity.UserID
				}
				result, err = limiter.Allow(ctx, rule, id, routeRequest.dubboArguments)
			} else {
				value := limitValue(routeRequest, rule.Subject, config.Field)
				if len(value) == 0 || len(value) > 4096 {
					return fail(400, "INVALID_ARGUMENT", "缺少有效的限流字段")
				}
				result, err = limiter.AllowValue(ctx, rule, config.Field+"\x00"+value)
			}
			return limitFailure(routeRequest, result, err)
		}, nil
	}
}

// 读取 HTTP 元数据或 Dubbo 已解析的字段。流式 HTTP 的 Body 永远不被插件提前读走。
func limitValue(r *routeRequest, subject ratelimit.Subject, field string) string {
	switch subject {
	case ratelimit.Route:
		route := r.resolved.Route
		return r.resolved.ServiceName + " " + route.Host + " " + route.HTTPMethod + " " + route.Path
	case ratelimit.Query:
		q, err := url.ParseQuery(r.request.URL.RawQuery)
		if err == nil && len(q[field]) == 1 {
			return strings.TrimSpace(q.Get(field))
		}
	case ratelimit.Field:
		if len(r.dubboArguments) == 1 {
			fields, _ := r.dubboArguments[0].(map[string]any)
			if v, ok := fields[field].(string); ok {
				return strings.TrimSpace(v)
			}
		}
	default:
		return route.RequestValue(r.request, string(subject), field)
	}
	return ""
}

func limitFailure(r *routeRequest, decision ratelimit.Decision, err error) *requestFailure {
	if err != nil {
		switch {
		case errors.Is(err, ratelimit.ErrInvalidPhone):
			return fail(http.StatusBadRequest, "INVALID_ARGUMENT", "手机号格式不正确")
		case errors.Is(err, ratelimit.ErrMissingIdentity):
			return fail(http.StatusUnauthorized, "UNAUTHENTICATED", "未登录或登录已过期")
		default:
			slog.WarnContext(r.request.Context(), "网关业务限流不可用", "path", r.resolved.Route.Path)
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
