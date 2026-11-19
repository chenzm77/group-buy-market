package httpapi

import (
	"net/http"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// executionPlan 是每条路由的第三层 HTTP 处理器，运行鉴权后插件，再进入装配好的协议流程。
type executionPlan struct {
	resolved         route.ResolvedRoute
	behavior         compiledBehavior
	protocolPipeline func(http.ResponseWriter, *routeRequest)
}

func (p *executionPlan) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	// 独立作为 http.Handler 调用时按路由权限检查匿名请求。
	if _, err := auth.Authorize(p.resolved.Route.Access, nil); err != nil {
		p.reject(w, r, identityFailure(err))
		return
	}
	p.serveAuthorized(w, r, nil)
}

func (p *executionPlan) serveAuthorized(w http.ResponseWriter, r *http.Request, session *auth.Session) {
	req := &routeRequest{request: r, resolved: p.resolved, session: session}
	if failure := runRequestPlugins(p.behavior.afterAuthorize, req); failure != nil {
		p.reject(w, r, failure)
		return
	}
	p.protocolPipeline(w, req)
}

func (p *executionPlan) reject(w http.ResponseWriter, r *http.Request, failure *requestFailure) {
	if result := p.behavior.reject(r.Context(), failure); result != nil {
		writeResponse(w, *result)
	} else if writer, ok := w.(*responseWriter); ok {
		writer.aborted = true
	}
}
