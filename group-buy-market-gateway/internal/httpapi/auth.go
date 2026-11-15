package httpapi

import (
	"encoding/json"
	"errors"
	"net/http"
	"reflect"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
)

// 本文件集中 Auth 的特殊 HTTP 适配，是否使用它们由 behavior.go 决定。
// 不改变用户是否登录的通用判断；原始凭证交给 Auth 校验或撤销。
func prepareRefresh(request *http.Request, caller *auth.Caller) *requestFailure {
	token, failure := credentialCookie(request, "refreshToken")
	if failure != nil {
		return failure
	}
	if token == "" {
		return fail(401, "REFRESH_TOKEN_REQUIRED", "缺少刷新凭证")
	}
	caller.RefreshToken = token
	return nil
}

func prepareLogout(request *http.Request, caller *auth.Caller) *requestFailure {
	token, failure := credentialCookie(request, "refreshToken")
	if failure != nil {
		return failure
	}
	sessionID, failure := credentialCookie(request, "sessionId")
	if failure != nil {
		return failure
	}
	caller.RefreshToken = token
	if sessionID != "" {
		caller.SessionID = sessionID
	}
	return nil
}

// 先验证 void 契约，再准备删除 Cookie；RPC 失败不会走到这里。
func logoutResponse(value any, secure bool) (response, error) {
	value, err := jsonValue(reflect.ValueOf(value), 0)
	if err != nil || value != nil {
		return response{}, errors.New("退出登录响应不符合 void 契约")
	}
	result, err := jsonResponse(nil)
	if err != nil {
		return response{}, err
	}
	for _, name := range []string{"sessionId", "refreshToken"} {
		cookie := credentialResponseCookie(name, "", -1, secure)
		cookie.Expires = time.Unix(1, 0).UTC()
		result.headers.Add("Set-Cookie", cookie.String())
	}
	return result, nil
}

func authTokensResponse(value any, secure bool) (response, error) {
	result, err := jsonValue(reflect.ValueOf(value), 0)
	if err != nil {
		return response{}, err
	}
	fields, ok := result.(map[string]any)
	if !ok {
		return response{}, errors.New("登录响应必须是对象")
	}
	credential, ok := fields["credential"].(map[string]any)
	if !ok {
		return response{}, errors.New("登录响应缺少凭证对象")
	}
	user, ok := fields["user"].(map[string]any)
	if !ok {
		return response{}, errors.New("登录响应缺少用户对象")
	}
	// 只允许 AuthUserDTO 的公开字段进入响应，新增凭证或内部字段不会自动被透传。
	publicUser := make(map[string]any, 5)
	for _, name := range []string{"publicUserId", "phone", "nickname", "avatar", "role"} {
		field := user[name]
		if field != nil {
			if _, ok := field.(string); !ok {
				return response{}, errors.New("登录用户字段类型不正确")
			}
		}
		publicUser[name] = field
	}
	if id, _ := publicUser["publicUserId"].(string); id == "" {
		return response{}, errors.New("登录响应缺少用户标识")
	}
	session, err := issuedCredentialCookie("sessionId", credential["sessionId"], credential["sessionTtlSeconds"], secure)
	if err != nil {
		return response{}, err
	}
	refresh, err := issuedCredentialCookie("refreshToken", credential["refreshTokenId"], credential["refreshTokenTtlSeconds"], secure)
	if err != nil {
		return response{}, err
	}
	// 先完成所有校验与 JSON 编码，再写任何 Header。不能写了一个 Cookie 才发现第二个无效。
	body, err := json.Marshal(map[string]any{"user": publicUser})
	if err != nil {
		return response{}, err
	}
	return response{
		status: http.StatusOK,
		headers: http.Header{
			"Content-Type": {"application/json; charset=utf-8"},
			"Set-Cookie":   {session.String(), refresh.String()},
		},
		body: body,
	}, nil
}

func issuedCredentialCookie(name string, rawToken, rawTTL any, secure bool) (*http.Cookie, error) {
	token, ok := rawToken.(string)
	if !ok || token == "" || len(token) > 256 {
		return nil, errors.New("登录凭证格式不正确")
	}
	// Java TTL 字段是 Long，Hessian 解码后为 int64；不接受字符串或浮点数猜测。
	seconds, ok := rawTTL.(int64)
	if !ok || seconds <= 0 || int64(int(seconds)) != seconds {
		return nil, errors.New("登录凭证有效期不正确")
	}
	cookie := credentialResponseCookie(name, token, int(seconds), secure)
	if err := cookie.Valid(); err != nil {
		return nil, errors.New("登录凭证不能安全写入 Cookie")
	}
	return cookie, nil
}

func credentialResponseCookie(name, token string, maxAge int, secure bool) *http.Cookie {
	// 固定 host-only + Path=/，签发与删除始终相同；路由别名和 logout 也能取得凭证。
	// refreshToken 虽随请求携带，但前处理只在 Auth refresh/logout 中向 RPC 透传。
	return &http.Cookie{Name: name, Value: token, Path: "/", MaxAge: maxAge,
		HttpOnly: true, Secure: secure, SameSite: http.SameSiteLaxMode}
}
