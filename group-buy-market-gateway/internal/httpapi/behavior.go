package httpapi

import (
	"context"
	"net/http"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// call 保存单次请求的数据；编译后的方案不会持有它。
type call struct {
	request   *http.Request
	resolved  route.ResolvedRoute
	caller    auth.Caller
	arguments []any
}

type requestStep func(*call) *requestFailure
type responseStep func(http.Header)

// routeBehavior 是已编译的能力组合；阶段顺序由处理器固定。
type routeBehavior struct {
	parseArguments       func(*http.Request, []string) ([]any, error)
	buildSuccessResponse func(any) (response, error)
	buildFailureResponse func(*requestFailure) response
	access               []requestStep
	beforeInvoke         []requestStep
	response             []responseStep
}

func (b routeBehavior) reject(ctx context.Context, failure *requestFailure) *response {
	if failure == nil || ctx.Err() != nil {
		return nil
	}
	result := b.buildFailureResponse(failure)
	if result.headers == nil {
		result.headers = make(http.Header)
	}
	for name, values := range failure.headers {
		result.headers[name] = append([]string(nil), values...)
	}
	b.headers(result.headers)
	return &result
}
func (b routeBehavior) headers(headers http.Header) {
	for _, step := range b.response {
		step(headers)
	}
}
func steps(handlers []requestStep, c *call) *requestFailure {
	for _, handle := range handlers {
		if failure := handle(c); failure != nil {
			return failure
		}
	}
	return nil
}
