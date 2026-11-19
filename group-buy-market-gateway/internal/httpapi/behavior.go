package httpapi

import (
	"context"
	"net/http"
)

type requestAdapter func(*http.Request, []string) ([]any, error)
type responseAdapter func(any) (response, error)
type errorAdapter func(*requestFailure) response
type requestPlugin func(*routeRequest) *requestFailure
type responsePlugin func(http.Header)

// compiledBehavior 持有这条路由从 Registry 选出的函数。请求和成功响应适配器仅用于 Dubbo。
type compiledBehavior struct {
	requestAdapter  requestAdapter
	responseAdapter responseAdapter
	errorAdapter    errorAdapter
	afterAuthorize  []requestPlugin
	beforeInvoke    []requestPlugin
	responsePlugins []responsePlugin
}

func (b compiledBehavior) reject(ctx context.Context, failure *requestFailure) *response {
	if failure == nil || ctx.Err() != nil {
		return nil
	}
	result := b.errorAdapter(failure)
	if result.headers == nil {
		result.headers = make(http.Header)
	}
	for name, values := range failure.headers {
		result.headers[name] = append([]string(nil), values...)
	}
	b.applyResponsePlugins(result.headers)
	return &result
}

func (b compiledBehavior) applyResponsePlugins(headers http.Header) {
	for _, plugin := range b.responsePlugins {
		plugin(headers)
	}
}

func runRequestPlugins(plugins []requestPlugin, req *routeRequest) *requestFailure {
	for _, plugin := range plugins {
		if failure := plugin(req); failure != nil {
			return failure
		}
	}
	return nil
}
