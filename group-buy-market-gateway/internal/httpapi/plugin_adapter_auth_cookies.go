package httpapi

import (
	"encoding/json"
	"errors"
	"net/http"
	"reflect"
	"time"
)

const refreshTokenCookiePath = "/api/auth"

// 两个响应适配器共用部署环境的 Cookie 属性。
type authCookieResponseAdapters struct {
	secure bool
}

// 先验证 void 契约，再准备删除 Cookie；RPC 失败不会走到这里。
func (adapters authCookieResponseAdapters) clearAuthCookies(value any) (response, error) {
	value, err := jsonValue(reflect.ValueOf(value), 0)
	if err != nil || value != nil {
		return response{}, errors.New("清除认证 Cookie 需要 void 响应")
	}
	result, err := jsonResponseAdapter(nil)
	if err != nil {
		return response{}, err
	}
	for _, cookie := range []*http.Cookie{
		expiredCredentialCookie("sessionId", "/", adapters.secure),
		expiredCredentialCookie("refreshToken", refreshTokenCookiePath, adapters.secure),
		expiredCredentialCookie("refreshToken", "/", adapters.secure),
	} {
		result.headers.Add("Set-Cookie", cookie.String())
	}
	return result, nil
}

func (adapters authCookieResponseAdapters) issueAuthCookies(value any) (response, error) {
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
	sessionCookie, err := issuedCredentialCookie("sessionId", "/", credential["sessionId"], credential["sessionTtlSeconds"], adapters.secure)
	if err != nil {
		return response{}, err
	}
	refreshCookie, err := issuedCredentialCookie("refreshToken", refreshTokenCookiePath, credential["refreshTokenId"], credential["refreshTokenTtlSeconds"], adapters.secure)
	if err != nil {
		return response{}, err
	}
	// 先完成所有校验与 JSON 编码，再写任何 Header。不能写了一个 Cookie 才发现第二个无效。
	body, err := json.Marshal(map[string]any{"user": publicUser})
	if err != nil {
		return response{}, err
	}
	// 清除旧根路径凭证，避免浏览器同时发送两个同名 Cookie。
	oldRefreshCookie := expiredCredentialCookie("refreshToken", "/", adapters.secure)
	return response{
		status: http.StatusOK,
		headers: http.Header{
			"Content-Type": {"application/json; charset=utf-8"},
			"Set-Cookie":   {sessionCookie.String(), refreshCookie.String(), oldRefreshCookie.String()},
		},
		body: body,
	}, nil
}

func issuedCredentialCookie(name, path string, rawToken, rawTTL any, secure bool) (*http.Cookie, error) {
	token, ok := rawToken.(string)
	if !ok || token == "" || len(token) > 256 {
		return nil, errors.New("登录凭证格式不正确")
	}
	// Java TTL 字段是 Long，Hessian 解码后为 int64；不接受字符串或浮点数猜测。
	seconds, ok := rawTTL.(int64)
	if !ok || seconds <= 0 || int64(int(seconds)) != seconds {
		return nil, errors.New("登录凭证有效期不正确")
	}
	cookie := credentialResponseCookie(name, token, path, int(seconds), secure)
	if err := cookie.Valid(); err != nil {
		return nil, errors.New("登录凭证不能安全写入 Cookie")
	}
	return cookie, nil
}

func expiredCredentialCookie(name, path string, secure bool) *http.Cookie {
	cookie := credentialResponseCookie(name, "", path, -1, secure)
	cookie.Expires = time.Unix(1, 0).UTC()
	return cookie
}

func credentialResponseCookie(name, token, path string, maxAge int, secure bool) *http.Cookie {
	return &http.Cookie{Name: name, Value: token, Path: path, MaxAge: maxAge,
		HttpOnly: true, Secure: secure, SameSite: http.SameSiteLaxMode}
}
