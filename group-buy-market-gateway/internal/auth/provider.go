package auth

import (
	"crypto/sha256"
	"errors"
	"fmt"
	"net/http"
	"strconv"
	"strings"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// Provider 由项目部署选择。身份先于选版确定，权限仍按选中版本校验。
// HTTP 双向清理仅处理当前提供方拥有的凭证，不能误删应用自己的 Cookie。
type Provider interface {
	Identify(*http.Request) (*Identity, error)
	VaryHeader() string
	FilterRequest(*http.Request)
	FilterResponse(*http.Response)
}

var ErrBadCredential = errors.New("凭证格式错误")

func CredentialCookie(request *http.Request, name string) (string, error) {
	cookies := request.CookiesNamed(name)
	if len(cookies) == 0 {
		return "", nil
	}
	if len(cookies) != 1 || len(cookies[0].Value) > 256 {
		return "", ErrBadCredential
	}
	return cookies[0].Value, nil
}

func (a *Authenticator) Identify(r *http.Request) (*Identity, error) {
	id, err := CredentialCookie(r, "sessionId")
	if err != nil {
		return nil, err
	}
	return a.Authenticate(r.Context(), route.OptionalLogin, id)
}
func (*Authenticator) VaryHeader() string { return "Cookie" }
func sessionCookie(name string) bool {
	return strings.EqualFold(name, "sessionId") || strings.EqualFold(name, "refreshToken")
}
func (*Authenticator) FilterRequest(r *http.Request) {
	cookies := r.Cookies()
	r.Header.Del("Cookie")
	for _, cookie := range cookies {
		if !sessionCookie(cookie.Name) {
			r.AddCookie(cookie)
		}
	}
}
func (*Authenticator) FilterResponse(r *http.Response) {
	values := r.Header.Values("Set-Cookie")
	r.Header.Del("Set-Cookie")
	for _, v := range values {
		if cookie, err := http.ParseSetCookie(v); err == nil && !sessionCookie(cookie.Name) {
			r.Header.Add("Set-Cookie", v)
		}
	}
}

// Anonymous 仅用于由上游自行认证的 PUBLIC 项目。
type Anonymous struct{}

func (Anonymous) Identify(*http.Request) (*Identity, error) { return nil, nil }
func (Anonymous) VaryHeader() string                        { return "" }
func (Anonymous) FilterRequest(*http.Request)               {}
func (Anonymous) FilterResponse(*http.Response)             {}

type apiKeys map[[32]byte]int64

// 只存指纹，ID 来自项目配置。原始凭证不进入日志、限流键或下游请求。
func NewAPIKeys(keys map[string]string) (Provider, error) {
	if len(keys) == 0 {
		return nil, fmt.Errorf("api-key 需要配置凭证")
	}
	store := apiKeys{}
	for id, secret := range keys {
		n, err := strconv.ParseInt(id, 10, 64)
		digest := sha256.Sum256([]byte(secret))
		if err != nil || n <= 0 || strconv.FormatInt(n, 10) != id || len(secret) < 32 || len(secret) > 4096 || strings.TrimSpace(secret) != secret || strings.ContainsAny(secret, "\r\n") || store[digest] != 0 {
			return nil, fmt.Errorf("api-key 要求正整数用户 ID 和互不重复的 32 至 4096 字节密钥")
		}
		store[digest] = n
	}
	return store, nil
}
func (k apiKeys) Identify(r *http.Request) (*Identity, error) {
	keys := r.Header.Values("X-API-Key")
	if len(keys) == 0 {
		return nil, nil
	}
	if len(keys) != 1 || len(keys[0]) > 4096 {
		return nil, ErrBadCredential
	}
	id := k[sha256.Sum256([]byte(keys[0]))]
	if id == 0 {
		return nil, ErrUnauthenticated
	}
	return &Identity{UserID: id, Role: "USER"}, nil
}
func (apiKeys) VaryHeader() string              { return "X-API-Key" }
func (apiKeys) FilterRequest(r *http.Request)   { r.Header.Del("X-API-Key") }
func (apiKeys) FilterResponse(r *http.Response) { r.Header.Del("X-API-Key") }
