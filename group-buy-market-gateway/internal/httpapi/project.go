package httpapi

import (
	"fmt"
	"net/http"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// 认证范围是一次独立部署。所有版本共享同一身份来源，避免选版与认证互相依赖。
func ProjectProvider(cfg config.Authentication, store auth.SessionStore) (auth.Provider, error) {
	switch cfg.Provider {
	case "session":
		return auth.New(store), nil
	case "none":
		return auth.Anonymous{}, nil
	case "api-key":
		return auth.NewAPIKeys(cfg.APIKeys)
	default:
		return nil, fmt.Errorf("未知认证提供方 %q", cfg.Provider)
	}
}

// 发布命令与在线网关都校验项目能力。预检不需要持有活跃的 Redis 连接。
func (registry *Registry) ProjectCompiler(settings config.Config) route.Compiler {
	fixed := settings.HTTPUpstreams
	provider := settings.Authentication.Provider
	hasRedis, hasDubbo := settings.Redis.Host != "", settings.Dubbo.ApplicationName != ""
	return func(r route.ResolvedRoute) (http.Handler, error) {
		contract := r.Route
		if versions, ok := fixed[r.ServiceName]; ok && contract.Backend.HTTP != nil && versions[r.ServiceVersion] == "" {
			return nil, fmt.Errorf("静态上游未配置 %s@%s", r.ServiceName, r.ServiceVersion)
		}
		if contract.Backend.Dubbo != nil && !hasDubbo {
			return nil, fmt.Errorf("该项目未启用 Dubbo")
		}
		if provider == "none" && contract.Access != route.Public {
			return nil, fmt.Errorf("未启用认证的项目只接受 PUBLIC")
		}
		if provider == "api-key" && contract.Access == route.Admin {
			return nil, fmt.Errorf("API Key 仅映射 USER 身份")
		}
		b := contract.Behavior
		if provider != "session" && (b.ResponseAdapter == "issue-auth-cookies.v1" || b.ResponseAdapter == "clear-auth-cookies.v1") {
			return nil, fmt.Errorf("签发或清理商城 Cookie 需要 session 认证")
		}
		for _, plugin := range b.BeforeInvoke {
			if plugin.Name == "attach-cookie-credentials.v1" && provider != "session" {
				return nil, fmt.Errorf("商城凭证提取需要 session 认证")
			}
			if plugin.Name == "rate-limit.v1" && !hasRedis {
				return nil, fmt.Errorf("限流插件需要启用 Redis")
			}
		}
		return registry.Compile(r)
	}
}
