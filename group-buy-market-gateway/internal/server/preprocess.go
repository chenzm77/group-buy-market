package server

import (
	"errors"
	"net/http"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// requestIdentity 只属于当前请求，缓存一次身份识别的结果（包括匿名和失败）。
// 灰度选版与后续鉴权共用它；不会跨请求缓存 Session。
type requestIdentity struct {
	request    *http.Request
	identities *auth.Authenticator
	loaded     bool
	session    *auth.Session
	failure    *requestFailure
}

func (i *requestIdentity) identify() (*auth.Session, *requestFailure) {
	if i.loaded {
		return i.session, i.failure
	}
	i.loaded = true
	sessionID, failure := credentialCookie(i.request, "sessionId")
	if failure != nil {
		i.failure = failure
		return nil, failure
	}
	session, err := i.identities.Authenticate(i.request.Context(), route.OptionalLogin, sessionID)
	i.session, i.failure = session, identityFailure(err)
	return i.session, i.failure
}

func (i *requestIdentity) authorize(access route.Access) (auth.Caller, *requestFailure) {
	switch access {
	case route.Public:
		return auth.Caller{}, nil
	case route.OptionalLogin, route.Login, route.Admin:
	default:
		return auth.Caller{}, identityFailure(auth.ErrInvalidAccess)
	}
	session, failure := i.identify()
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
