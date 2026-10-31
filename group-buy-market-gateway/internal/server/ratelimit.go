package server

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"strconv"
	"time"

	"dubbo.apache.org/dubbo-go/v3/common/constant"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/ratelimit"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// allowBusinessRequest 只是 HTTP 适配：拿可信身份、调用限流包、把拒绝转成响应。
// ctx 必须来自 prepareRequest；身份前处理已删除外来 x-gbm-*，并重新写入可信字段。
func allowBusinessRequest(w http.ResponseWriter, ctx context.Context, entry route.Entry, arguments []any, limits *ratelimit.Limiter) bool {
	attachments, _ := ctx.Value(constant.AttachmentKey).(map[string]any)
	userIDText, _ := attachments["x-gbm-user-id"].(string)
	userID, _ := strconv.ParseInt(userIDText, 10, 64)
	decision, err := limits.Allow(ctx, entry, userID, arguments)
	if ctx.Err() != nil {
		return false
	}
	if err != nil {
		switch {
		case errors.Is(err, ratelimit.ErrInvalidPhone):
			writeError(w, http.StatusBadRequest, "INVALID_ARGUMENT", "手机号格式不正确")
		case errors.Is(err, ratelimit.ErrMissingIdentity):
			writeError(w, http.StatusUnauthorized, "UNAUTHENTICATED", "未登录或登录已过期")
		default:
			// 不记录 Redis 原始错误、key、手机号或凭证。
			slog.Warn("网关业务限流不可用", "path", entry.Route.Path)
			writeError(w, http.StatusServiceUnavailable, "RATE_LIMIT_UNAVAILABLE", "服务暂不可用，请稍后重试")
		}
		return false
	}
	if !decision.Allowed {
		// Retry-After 使用向上取整的秒数，不能把剩余几十毫秒写成 0。
		seconds := max(int64(1), int64((decision.RetryAfter+time.Second-1)/time.Second))
		w.Header().Set("Retry-After", strconv.FormatInt(seconds, 10))
		w.Header().Set("Cache-Control", "no-store")
		writeError(w, http.StatusTooManyRequests, "BUSINESS_RATE_LIMITED", "操作太频繁，请稍后重试")
		return false
	}
	return true
}
