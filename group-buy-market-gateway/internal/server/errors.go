package server

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"strings"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/apperror"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// writeRPCError 统一分类 RPC 错误，最终 HTTP 表达由 writeRouteError 区分 JSON/支付通知纯文本。
func writeRPCError(w http.ResponseWriter, ctx context.Context, entry route.Entry, err error) {
	if ctx.Err() != nil || errors.Is(err, context.Canceled) {
		return // HTTP 请求已取消，不再尝试向断开的客户端写响应。
	}
	var appErr *apperror.AppException
	if errors.As(err, &appErr) {
		status := appExceptionStatus(appErr)
		if status == 0 {
			// 缺字段、未知分类或把 SUCCESS 装进异常，均视为上游错误契约异常。
			// 不猜测 code，不把 err.Error()、Java 类名或堆栈交给公网。
			slog.Warn("RPC 公共异常契约无效", "path", entry.Route.Path, "method", entry.Route.MethodName)
			writeRouteError(w, entry, http.StatusBadGateway, "INVALID_RPC_ERROR", "服务错误响应格式不支持")
			return
		}
		if status >= 500 {
			slog.Warn("后端服务返回异常", "path", entry.Route.Path, "code", appErr.Code, "category", appErr.Category.Name)
		} else {
			slog.Debug("业务请求被拒绝", "path", entry.Route.Path, "code", appErr.Code, "category", appErr.Category.Name)
		}
		// 服务端公共 Filter 负责脱敏，网关保留明确契约中的 code/info，不再包装 Result。
		writeRouteError(w, entry, status, appErr.Code, appErr.Info)
		return
	}
	if errors.Is(err, context.DeadlineExceeded) {
		slog.Warn("网关 RPC 调用超时", "path", entry.Route.Path, "method", entry.Route.MethodName)
		writeRouteError(w, entry, http.StatusGatewayTimeout, "RPC_TIMEOUT", "服务响应超时")
		return
	}
	slog.Warn("网关 RPC 调用失败", "path", entry.Route.Path, "method", entry.Route.MethodName, "error", err)
	writeRouteError(w, entry, http.StatusBadGateway, "RPC_FAILED", "服务调用失败")
}

// HTTP 只看 category；业务 code 可以是任意服务自定义的字符串，不拿它猜状态码。
func appExceptionStatus(e *apperror.AppException) int {
	if e == nil || e.Category == nil || strings.TrimSpace(e.Code) == "" || strings.TrimSpace(e.Info) == "" {
		return 0
	}
	switch e.Category.Name {
	case "INVALID_ARGUMENT":
		return http.StatusBadRequest
	case "UNAUTHENTICATED":
		return http.StatusUnauthorized
	case "FORBIDDEN":
		return http.StatusForbidden
	case "NOT_FOUND":
		return http.StatusNotFound
	case "CONFLICT":
		return http.StatusConflict
	case "INTERNAL":
		return http.StatusInternalServerError
	case "UNAVAILABLE":
		return http.StatusServiceUnavailable
	default:
		return 0
	}
}
