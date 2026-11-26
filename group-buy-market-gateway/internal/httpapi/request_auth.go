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
	accountBanned bool
	session       *auth.Session
	failure       *requestFailure
}

func (authentication *requestAuth) identify() (*auth.Session, *requestFailure) {
	if authentication.loaded {
		return authentication.session, authentication.failure
	}
	authentication.loaded = true
	sessionID, failure := credentialCookie(authentication.request, "sessionId")
	if failure != nil {
		authentication.failure = failure
		return nil, failure
	}
	session, err := authentication.authenticator.Authenticate(authentication.request.Context(), route.OptionalLogin, sessionID)
	if errors.Is(err, auth.ErrAccountBanned) {
		// 封禁账号按匿名身份选版，由最终路由的访问策略决定是否拒绝。
		authentication.accountBanned = true
		return nil, nil
	}
	authentication.session, authentication.failure = session, identityFailure(err)
	return authentication.session, authentication.failure
}

func (authentication *requestAuth) authorize(access route.Access) (*auth.Session, *requestFailure) {
	switch access {
	case route.Public:
		return nil, nil
	case route.OptionalLogin, route.Login, route.Admin:
	default:
		return nil, identityFailure(auth.ErrInvalidAccess)
	}

	session, failure := authentication.identify()
	if failure != nil {
		return nil, failure
	}
	if authentication.accountBanned && access != route.OptionalLogin {
		return nil, fail(http.StatusForbidden, "USER_BANNED", "用户已禁用")
	}

	session, err := auth.Authorize(access, session)
	return session, identityFailure(err)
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
