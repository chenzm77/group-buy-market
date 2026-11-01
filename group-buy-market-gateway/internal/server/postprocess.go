package server

import (
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"reflect"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// isAuthResponse 按 RPC 身份识别，不把专用处理绑死在某个 URL 上。
func isAuthResponse(entry route.Entry) bool {
	if entry.Route.InterfaceName != authInterface {
		return false
	}
	switch entry.Route.MethodName {
	case "login", "refresh", "logout":
		return true
	default:
		return false
	}
}

// writeRouteResult 是成功响应的唯一分派点；普通接口仍使用原来的 JSON 写回。
func writeRouteResult(w http.ResponseWriter, entry route.Entry, value any, cookieSecure bool) error {
	if isAlipayNotify(entry) {
		// SDK 可能返回指向通用值的指针，沿用统一的解包规则。
		result, err := jsonValue(reflect.ValueOf(value), 0)
		if err != nil || result != "success" {
			return errors.New("支付通知没有返回约定的成功确认")
		}
		writeAlipayReply(w, http.StatusOK, "success")
		return nil
	}
	if !isAuthResponse(entry) {
		return writeResult(w, value)
	}
	if entry.Route.MethodName == "logout" {
		// Java 契约为 void，先确认返回形状，再清 Cookie，避免错误响应产生部分副作用。
		result, err := jsonValue(reflect.ValueOf(value), 0)
		if err != nil || result != nil {
			return errors.New("退出登录响应不符合 void 契约")
		}
		for _, name := range []string{"sessionId", "refreshToken"} {
			cookie := credentialResponseCookie(name, "", -1, cookieSecure)
			cookie.Expires = time.Unix(1, 0).UTC()
			http.SetCookie(w, cookie)
		}
		return writeResult(w, nil)
	}
	return writeAuthTokens(w, value, cookieSecure)
}

func writeAuthTokens(w http.ResponseWriter, value any, secure bool) error {
	result, err := jsonValue(reflect.ValueOf(value), 0)
	if err != nil {
		return err
	}
	fields, ok := result.(map[string]any)
	if !ok {
		return errors.New("登录响应必须是对象")
	}
	credential, ok := fields["credential"].(map[string]any)
	if !ok {
		return errors.New("登录响应缺少凭证对象")
	}
	user, ok := fields["user"].(map[string]any)
	if !ok {
		return errors.New("登录响应缺少用户对象")
	}
	// 只允许 AuthUserDTO 的公开字段进入响应，新增凭证或内部字段不会自动被透传。
	publicUser := make(map[string]any, 5)
	for _, name := range []string{"publicUserId", "phone", "nickname", "avatar", "role"} {
		field := user[name]
		if field != nil {
			if _, ok := field.(string); !ok {
				return errors.New("登录用户字段类型不正确")
			}
		}
		publicUser[name] = field
	}
	if id, _ := publicUser["publicUserId"].(string); id == "" {
		return errors.New("登录响应缺少用户标识")
	}
	session, err := issuedCredentialCookie("sessionId", credential["sessionId"], credential["sessionTtlSeconds"], secure)
	if err != nil {
		return err
	}
	refresh, err := issuedCredentialCookie("refreshToken", credential["refreshTokenId"], credential["refreshTokenTtlSeconds"], secure)
	if err != nil {
		return err
	}
	// 先完成所有校验与 JSON 编码，再写任何 Header。不能写了一个 Cookie 才发现第二个无效。
	body, err := json.Marshal(map[string]any{"user": publicUser})
	if err != nil {
		return err
	}
	http.SetCookie(w, session)
	http.SetCookie(w, refresh)
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(http.StatusOK)
	_, _ = w.Write(body)
	return nil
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

// writeRouteError 只改变支付通知的 HTTP 表达，不改变通用错误分类或业务判断。
func writeRouteError(w http.ResponseWriter, entry route.Entry, status int, code, info string) {
	if isAlipayNotify(entry) {
		writeAlipayReply(w, status, "failure")
		return
	}
	writeError(w, status, code, info)
}

func writeAlipayReply(w http.ResponseWriter, status int, text string) {
	w.Header().Set("Content-Type", "text/plain; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(status)
	_, _ = io.WriteString(w, text) // 不加 JSON 引号、换行或其他包装。
}
