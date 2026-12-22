package httpapi

import (
	"net/http"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// routeRequest 保存选路、鉴权之后的单次请求数据。
type routeRequest struct {
	request         *http.Request
	resolved        route.ResolvedRoute
	provider        auth.Provider
	identity        *auth.Identity // 当前路由允许使用的已验证身份，匿名为 nil。
	cookieSessionID string         // 插件从 Cookie 读取，交给下游校验或撤销。
	refreshToken    string
	dubboArguments  []any
}
