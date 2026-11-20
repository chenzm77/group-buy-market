package httpapi

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"strings"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/apperror"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// requestFailure 是网关内部的失败原因，不是后端 RPC 的 Result 包装。
// 各阶段只返回状态、公开错误信息和必要响应头，最终格式交给 compiledBehavior。
type requestFailure struct {
	status  int
	code    string
	info    string
	headers http.Header
}

func fail(status int, code, info string) *requestFailure {
	return &requestFailure{status: status, code: code, info: info}
}

// 参数解析器可声明自己要求的媒体类型；新增 XML 等解析器不必修改错误分类器。
// message 由网关代码给出，不得使用外部请求或 SDK 错误原文。
type contentTypeError struct {
	message string
}

func (e *contentTypeError) Error() string {
	return e.message
}

// 参数解析器返回原始错误，此处统一转为不泄露内部数据的 HTTP 错误。
func argumentFailure(err error) *requestFailure {
	var tooLarge *http.MaxBytesError
	var mediaType *contentTypeError
	switch {
	case errors.As(err, &tooLarge):
		return fail(http.StatusRequestEntityTooLarge, "PAYLOAD_TOO_LARGE", "请求体不能超过 1 MiB")
	case errors.As(err, &mediaType):
		return fail(http.StatusUnsupportedMediaType, "UNSUPPORTED_MEDIA_TYPE", mediaType.Error())
	default:
		return fail(http.StatusBadRequest, "INVALID_ARGUMENT", "请求参数格式不正确")
	}
}

// rpcFailure 只分类 RPC 错误，不决定 JSON/纯文本，也不写响应。
func rpcFailure(ctx context.Context, resolvedRoute route.ResolvedRoute, err error) *requestFailure {
	if ctx.Err() != nil || errors.Is(err, context.Canceled) {
		return nil // HTTP 请求已取消，不再尝试向断开的客户端写响应。
	}
	var appErr *apperror.AppException
	if errors.As(err, &appErr) {
		status := appExceptionStatus(appErr)
		if status == 0 {
			// 缺字段、未知分类或把 SUCCESS 装进异常，均视为上游错误契约异常。
			// 不猜测 code，不把 err.Error()、Java 类名或堆栈交给公网。
			slog.WarnContext(ctx, "RPC 公共异常契约无效", "path", resolvedRoute.Route.Path, "rpcMethod", resolvedRoute.Route.Backend.Dubbo.MethodName)
			return fail(http.StatusBadGateway, "INVALID_RPC_ERROR", "服务错误响应格式不支持")
		}
		if status >= 500 {
			slog.WarnContext(ctx, "后端服务返回异常", "path", resolvedRoute.Route.Path, "errorCode", appErr.Code, "errorCategory", appErr.Category.Name)
		} else {
			slog.DebugContext(ctx, "业务请求被拒绝", "path", resolvedRoute.Route.Path, "errorCode", appErr.Code, "errorCategory", appErr.Category.Name)
		}
		// 服务端公共 Filter 负责脱敏，网关保留明确契约中的 code/info，不再包装 Result。
		return fail(status, appErr.Code, appErr.Info)
	}
	if errors.Is(err, context.DeadlineExceeded) {
		slog.WarnContext(ctx, "网关 RPC 调用超时", "path", resolvedRoute.Route.Path, "rpcMethod", resolvedRoute.Route.Backend.Dubbo.MethodName)
		return fail(http.StatusGatewayTimeout, "RPC_TIMEOUT", "服务响应超时")
	}
	slog.WarnContext(ctx, "网关 RPC 调用失败", "path", resolvedRoute.Route.Path, "rpcMethod", resolvedRoute.Route.Backend.Dubbo.MethodName, "error", err)
	return fail(http.StatusBadGateway, "RPC_FAILED", "服务调用失败")
}

// HTTP 只看 category；业务 code 可以是任意服务自定义的字符串，不拿它猜状态码。
func appExceptionStatus(appException *apperror.AppException) int {
	if appException == nil || appException.Category == nil || strings.TrimSpace(appException.Code) == "" || strings.TrimSpace(appException.Info) == "" {
		return 0
	}
	switch appException.Category.Name {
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
