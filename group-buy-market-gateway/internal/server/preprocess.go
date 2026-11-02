package server

import (
	"errors"
	"net/http"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// authenticate 只执行 Route 声明的通用身份要求。
// 返回明确的身份字段，供限流和 RPC 使用；不拼装 attachment，也不写 HTTP 响应。
func authenticate(request *http.Request, access route.Access, identities *auth.Authenticator) (auth.Caller, *requestFailure) {
	var sessionID string
	if access != route.Public {
		var failure *requestFailure
		sessionID, failure = credentialCookie(request, "sessionId")
		if failure != nil {
			return auth.Caller{}, failure
		}
	}
	session, err := identities.Authenticate(request.Context(), access, sessionID)
	if err != nil {
		switch {
		case errors.Is(err, auth.ErrUnauthenticated):
			return auth.Caller{}, fail(401, "UNAUTHENTICATED", "未登录或登录已过期")
		case errors.Is(err, auth.ErrForbidden):
			return auth.Caller{}, fail(403, "FORBIDDEN", "需要管理员身份")
		case errors.Is(err, auth.ErrInvalidAccess):
			return auth.Caller{}, fail(503, "INVALID_ACCESS_POLICY", "接口访问配置不可用")
		default:
			return auth.Caller{}, fail(503, "IDENTITY_UNAVAILABLE", "身份服务暂不可用")
		}
	}
	if session == nil {
		return auth.Caller{}, nil
	}
	return auth.Caller{UserID: session.UserID, Role: session.Role, Phone: session.Phone, SessionID: session.SessionID}, nil
}

func credentialCookie(request *http.Request, name string) (string, *requestFailure) {
	cookies := request.CookiesNamed(name)
	if len(cookies) == 0 {
		return "", nil
	}
	// 同名 Cookie 可能来自不同 Path，不擅自选第一个；也不接受超长凭证。
	if len(cookies) != 1 || len(cookies[0].Value) > 256 {
		return "", fail(400, "INVALID_CREDENTIAL", "登录凭证格式不正确")
	}
	return cookies[0].Value, nil
}
