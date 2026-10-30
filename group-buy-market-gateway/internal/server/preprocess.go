package server

import (
	"context"
	"errors"
	"net/http"
	"strconv"
	"strings"

	"dubbo.apache.org/dubbo-go/v3/common/constant"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

const authInterface = "com.github.chenzm77.auth.api.IAuthService"

// 这里只描述前处理失败的 HTTP 表达，不替代后续 Java AppException 的响应适配。
type preprocessError struct {
	status int
	code   string
	info   string
}

// prepareRequest 做两件独立的事：通用身份校验 + 必要的 Route 专用凭证提取。
// 不读 JSON 参数、不调用业务 RPC、不设置响应 Cookie。
func prepareRequest(request *http.Request, entry route.Entry, identities *auth.Authenticator) (context.Context, *preprocessError) {
	attachments := make(map[string]any)
	var sessionID string
	if entry.Route.Access != route.Public {
		var failure *preprocessError
		sessionID, failure = credentialCookie(request, "sessionId")
		if failure != nil {
			return nil, failure
		}
	}
	session, err := identities.Authenticate(request.Context(), entry.Route.Access, sessionID)
	if err != nil {
		switch {
		case errors.Is(err, auth.ErrUnauthenticated):
			return nil, &preprocessError{401, "UNAUTHENTICATED", "未登录或登录已过期"}
		case errors.Is(err, auth.ErrForbidden):
			return nil, &preprocessError{403, "FORBIDDEN", "需要管理员身份"}
		case errors.Is(err, auth.ErrInvalidAccess):
			return nil, &preprocessError{503, "INVALID_ACCESS_POLICY", "接口访问配置不可用"}
		default:
			return nil, &preprocessError{503, "IDENTITY_UNAVAILABLE", "身份服务暂不可用"}
		}
	}
	if session != nil {
		// 身份只来自 Redis 中的可信 Session，不复制客户端自报的 x-gbm-* Header。
		attachments["x-gbm-user-id"] = strconv.FormatInt(session.UserID, 10)
		attachments["x-gbm-role"] = session.Role
		attachments["x-gbm-session-id"] = session.SessionID
		if session.Phone != "" {
			attachments["x-gbm-phone"] = session.Phone
		}
	}
	if failure := prepareSpecialCredentials(request, entry, attachments); failure != nil {
		return nil, failure
	}
	return trustedAttachmentContext(request.Context(), attachments), nil
}

// 专用前处理按 RPC 身份选择，避免改了 URL 就失效；它并不绑定 PUBLIC 权限。
// login 的手机号/验证码已经在普通 JSON 参数里，不需要在这里重复处理。
func prepareSpecialCredentials(request *http.Request, entry route.Entry, attachments map[string]any) *preprocessError {
	if entry.Route.InterfaceName != authInterface {
		return nil
	}
	switch entry.Route.MethodName {
	case "refresh", "logout":
		token, failure := credentialCookie(request, "refreshToken")
		if failure != nil {
			return failure
		}
		if token == "" && entry.Route.MethodName == "refresh" {
			return &preprocessError{401, "REFRESH_TOKEN_REQUIRED", "缺少刷新凭证"}
		}
		if token != "" {
			attachments["x-gbm-refresh-token"] = token // 是否有效由 Auth 校验，网关不查 refresh_token:。
		}
		if entry.Route.MethodName == "logout" {
			sessionID, failure := credentialCookie(request, "sessionId")
			if failure != nil {
				return failure
			}
			if sessionID != "" {
				// 这里只给 Auth 传递“待撤销的凭证”，不把它当作已认证身份。
				attachments["x-gbm-session-id"] = sessionID
			}
		}
	}
	return nil
}

func credentialCookie(request *http.Request, name string) (string, *preprocessError) {
	cookies := request.CookiesNamed(name)
	if len(cookies) == 0 {
		return "", nil
	}
	// 同名 Cookie 可能来自不同 Path，不擅自选第一个；也不接受超长凭证。
	if len(cookies) != 1 || len(cookies[0].Value) > 256 {
		return "", &preprocessError{400, "INVALID_CREDENTIAL", "登录凭证格式不正确"}
	}
	return cookies[0].Value, nil
}

// 每次请求创建一份 attachment；不修改共享引用或上游 context 中的 Map。
// 保留非身份信息（如后续 OTel 的传播字段），身份字段则全部由本次前处理重新产生。
func trustedAttachmentContext(ctx context.Context, identity map[string]any) context.Context {
	attachments := make(map[string]any)
	copyUntrusted := func(key string, value any) {
		if !strings.HasPrefix(strings.ToLower(key), "x-gbm-") {
			attachments[key] = value
		}
	}
	switch existing := ctx.Value(constant.AttachmentKey).(type) {
	case map[string]any:
		for key, value := range existing {
			copyUntrusted(key, value)
		}
	case map[string]string:
		for key, value := range existing {
			copyUntrusted(key, value)
		}
	}
	for key, value := range identity {
		attachments[key] = value
	}
	return context.WithValue(ctx, constant.AttachmentKey, attachments)
}
