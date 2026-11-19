package httpapi

import (
	"encoding/json"
	"fmt"
	"net/http"
	"slices"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// attach-cookie-credentials.v1 按路由声明将 Cookie 凭证附加到本次 Dubbo 调用。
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
	return func(req *routeRequest) *requestFailure {
		for _, name := range names {
			value, failure := credentialCookie(req.request, name)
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
				req.refreshToken = value
			case "sessionId":
				req.cookieSessionID = value
			}
		}
		return nil
	}, nil
}
