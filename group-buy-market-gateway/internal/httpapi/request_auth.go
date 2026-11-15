package httpapi

import (
	"errors"
	"net/http"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// requestAuth 负责一次 HTTP 请求的身份识别和访问权限检查。
// 缓存本次识别结果（包括匿名和失败），供灰度选版与后续鉴权复用；不会跨请求缓存 Session。
type requestAuth struct {
	request       *http.Request
	authenticator *auth.Authenticator
	loaded        bool
	session       *auth.Session
	failure       *requestFailure
}

func (a *requestAuth) identify() (*auth.Session, *requestFailure) {
	if a.loaded {
		return a.session, a.failure
	}
	a.loaded = true
	sessionID, failure := credentialCookie(a.request, "sessionId")
	if failure != nil {
		a.failure = failure
		return nil, failure
	}
	session, err := a.authenticator.Authenticate(a.request.Context(), route.OptionalLogin, sessionID)
	a.session, a.failure = session, identityFailure(err)
	return a.session, a.failure
}

func (a *requestAuth) authorize(access route.Access) (auth.Caller, *requestFailure) {
	switch access {
	case route.Public:
		return auth.Caller{}, nil
	case route.OptionalLogin, route.Login, route.Admin:

	default:
		return auth.Caller{}, identityFailure(auth.ErrInvalidAccess)
	}

	session, failure := a.identify()
	if failure != nil {
		return auth.Caller{}, failure
	}

	session, err := auth.Authorize(access, session)
	if err != nil {
		return auth.Caller{}, identityFailure(err)
	}
	if session == nil {
		return auth.Caller{}, nil
	}

	return auth.Caller{UserID: session.UserID, Role: session.Role, Phone: session.Phone, SessionID: session.SessionID}, nil
}

func identityFailure(err error) *requestFailure {
	switch {
	case err == nil:
		return nil
	case errors.Is(err, auth.ErrUnauthenticated):
		return fail(401, "UNAUTHENTICATED", "未登录或登录已过期")
	case errors.Is(err, auth.ErrForbidden):
		return fail(403, "FORBIDDEN", "需要管理员身份")
	case errors.Is(err, auth.ErrInvalidAccess):
		return fail(503, "INVALID_ACCESS_POLICY", "接口访问配置不可用")
	default:
		return fail(503, "IDENTITY_UNAVAILABLE", "身份服务暂不可用")
	}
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
