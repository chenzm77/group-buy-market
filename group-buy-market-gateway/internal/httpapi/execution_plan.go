package httpapi

import (
	"net/http"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// executionPlan 的成员只读；各阶段只操作 call 中的本次请求数据。
type executionPlan struct {
	resolved route.ResolvedRoute
	behavior compiledBehavior
	execute  func(http.ResponseWriter, *call)
}

func (p *executionPlan) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	c := &call{request: r, resolved: p.resolved, caller: auth.CallerFromContext(r.Context())}
	if failure := runRequestPlugins(p.behavior.afterAuthorize, c); failure != nil {
		p.reject(w, r, failure)
		return
	}
	p.execute(w, c)
}

func (p *executionPlan) reject(w http.ResponseWriter, r *http.Request, failure *requestFailure) {
	if result := p.behavior.reject(r.Context(), failure); result != nil {
		writeResponse(w, *result)
	} else if writer, ok := w.(*responseWriter); ok {
		writer.aborted = true
	}
}
