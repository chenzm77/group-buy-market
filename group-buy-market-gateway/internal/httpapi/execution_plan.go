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

func (plan *executionPlan) ServeHTTP(w http.ResponseWriter, httpRequest *http.Request) {
	// 独立作为 http.Handler 调用时按路由权限检查匿名请求。
	if _, err := auth.Authorize(plan.resolved.Route.Access, nil); err != nil {
		plan.reject(w, httpRequest, identityFailure(err))
		return
	}
	plan.serveAuthorized(w, httpRequest, nil, auth.New(nil))
}

func (plan *executionPlan) serveAuthorized(w http.ResponseWriter, httpRequest *http.Request, identity *auth.Identity, provider auth.Provider) {
	routeRequest := &routeRequest{request: httpRequest, resolved: plan.resolved, identity: identity, provider: provider}
	if failure := runRequestPlugins(plan.behavior.afterAuthorize, routeRequest); failure != nil {
		plan.reject(w, httpRequest, failure)
		return
	}
	plan.protocolPipeline(w, routeRequest)
}

func (plan *executionPlan) reject(w http.ResponseWriter, httpRequest *http.Request, failure *requestFailure) {
	if result := plan.behavior.reject(httpRequest.Context(), failure); result != nil {
		writeResponse(w, *result)
	} else if writer, ok := w.(*responseWriter); ok {
		writer.aborted = true
	}
}
