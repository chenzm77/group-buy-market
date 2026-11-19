package httpapi

import (
	"bytes"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"slices"
	"strings"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/ratelimit"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

func compileAttachCookieCredentialsPlugin(raw json.RawMessage, rt route.Route) (requestPlugin, error) {
	if rt.Backend.Type != "dubbo" {
		return nil, fmt.Errorf("Cookie 凭证只能附加到 Dubbo 调用")
	}
	var config struct {
		Required []string `json:"required"`
		Optional []string `json:"optional"`
	}
	if err := decodeConfig(raw, &config); err != nil {
		return nil, err
	}
	names := append(config.Required, config.Optional...)
	if len(names) == 0 {
		return nil, fmt.Errorf("至少声明一个 required 或 optional 凭证")
	}
	for i, name := range names {
		if name != "refreshToken" && name != "sessionId" {
			return nil, fmt.Errorf("不支持的 Cookie 凭证 %q", name)
		}
		if slices.Contains(names[:i], name) {
			return nil, fmt.Errorf("重复的 Cookie 凭证 %q", name)
		}
	}
	return func(c *call) *requestFailure {
		for _, name := range names {
			value, failure := credentialCookie(c.request, name)
			if failure != nil {
				return failure
			}
			if value == "" {
				if !slices.Contains(config.Required, name) {
					continue
				}
				if name == "refreshToken" {
					return fail(http.StatusUnauthorized, "REFRESH_TOKEN_REQUIRED", "缺少刷新凭证")
				}
				return fail(http.StatusUnauthorized, "SESSION_ID_REQUIRED", "缺少会话凭证")
			}
			switch name {
			case "refreshToken":
				c.caller.RefreshToken = value
			case "sessionId":
				c.caller.SessionID = value
			}
		}
		return nil
	}, nil
}

func rateLimitPluginFactory(limiter *ratelimit.Limiter) requestPluginFactory {
	return func(raw json.RawMessage, rt route.Route) (requestPlugin, error) {
		var config struct {
			Name      string              `json:"name"`
			Subject   ratelimit.Subject   `json:"subject"`
			Algorithm ratelimit.Algorithm `json:"algorithm"`
			WindowMS  int                 `json:"windowMs"`
			Limit     int                 `json:"limit"`
		}
		if err := decodeConfig(raw, &config); err != nil {
			return nil, err
		}
		if config.Name == "" || strings.ContainsAny(config.Name, ": \t\r\n") || config.WindowMS < 1 || config.WindowMS > 86400000 || config.Limit < 1 {
			return nil, fmt.Errorf("限流参数非法")
		}
		if config.Subject != ratelimit.User && config.Subject != ratelimit.Phone {
			return nil, fmt.Errorf("不支持的限流主体 %q", config.Subject)
		}
		if config.Subject == ratelimit.Phone && rt.Backend.Type != "dubbo" {
			return nil, fmt.Errorf("手机号限流需要已解析的 Dubbo DTO")
		}
		if config.Subject == ratelimit.User && rt.Access != route.Login && rt.Access != route.Admin {
			return nil, fmt.Errorf("用户限流需要 LOGIN/ADMIN")
		}
		if config.Algorithm != ratelimit.SlidingWindow && (config.Algorithm != ratelimit.Cooldown || config.Limit != 1) {
			return nil, fmt.Errorf("限流算法或参数非法")
		}
		rule := &ratelimit.Rule{
			Name:      config.Name,
			Subject:   config.Subject,
			Algorithm: config.Algorithm,
			Window:    time.Duration(config.WindowMS) * time.Millisecond,
			Limit:     config.Limit,
		}
		return func(c *call) *requestFailure {
			return checkBusinessLimit(c.request.Context(), c.resolved, rule, c.caller.UserID, c.arguments, limiter)
		}, nil
	}
}

func compileSetResponseHeadersPlugin(raw json.RawMessage) (responsePlugin, error) {
	var config struct {
		Set map[string]string `json:"set"`
	}
	if err := decodeConfig(raw, &config); err != nil {
		return nil, err
	}
	if len(config.Set) == 0 {
		return nil, fmt.Errorf("必须提供响应头 set")
	}
	for k, v := range config.Set {
		if !validHeader(k) || strings.ContainsAny(v, "\r\n") || protectedHeader(k) {
			return nil, fmt.Errorf("不允许配置响应头 %s", k)
		}
	}
	return func(h http.Header) {
		for k, v := range config.Set {
			h.Set(k, v)
		}
	}, nil
}

func decodeConfig(raw json.RawMessage, target any) error {
	raw = bytes.TrimSpace(raw)
	if len(raw) == 0 || raw[0] != '{' {
		return fmt.Errorf("组件 config 必须是对象")
	}
	decoder := json.NewDecoder(bytes.NewReader(raw))
	decoder.DisallowUnknownFields()
	if err := decoder.Decode(target); err != nil {
		return err
	}
	if err := decoder.Decode(new(any)); err != io.EOF {
		return fmt.Errorf("组件 config 包含多余内容")
	}
	return nil
}

func validHeader(s string) bool {
	if s == "" {
		return false
	}
	for _, c := range s {
		if !(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || strings.ContainsRune("!#$%&'*+-.^_`|~", c)) {
			return false
		}
	}
	return true
}

func protectedHeader(s string) bool {
	switch strings.ToLower(s) {
	case "connection", "upgrade", "transfer-encoding", "content-length", "trailer", "keep-alive", "proxy-connection", "set-cookie":
		return true
	}
	return false
}
