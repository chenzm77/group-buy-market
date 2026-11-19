package httpapi

import (
	"bytes"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"strings"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/ratelimit"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

type protocolCompiler func(*executionPlan) error
type requestAdapter func(*http.Request, []string) ([]any, error)
type responseAdapter func(any) (response, error)
type errorAdapter func(*requestFailure) response
type requestFactory func(json.RawMessage, route.Route) (requestStep, error)
type responseFactory func(json.RawMessage) (responseStep, error)

// Registry 保存装配路由执行计划所需的协议处理器、适配器和插件。
type Registry struct {
	rpcClient RPCInvoker
	proxy     *HTTPProxy
	protocols map[string]protocolCompiler
	requests  map[string]requestAdapter
	responses map[string]responseAdapter
	errors    map[string]errorAdapter
	access    map[string]requestFactory
	before    map[string]requestFactory
	headers   map[string]responseFactory
}

func NewRegistry(cookieSecure bool, limiter *ratelimit.Limiter, rpcClient RPCInvoker, proxy *HTTPProxy) *Registry {
	r := &Registry{
		rpcClient: rpcClient,
		proxy:     proxy,
		requests: map[string]requestAdapter{
			"single-dto.v1":  requestArguments,
			"alipay-form.v1": alipayNotifyArguments},
		responses: map[string]responseAdapter{
			"json.v1":        jsonResponse,
			"alipay-text.v1": alipaySuccessResponse,
			"auth-cookies.v1": func(v any) (response, error) {
				return authTokensResponse(v, cookieSecure)
			},
			"logout-cookies.v1": func(v any) (response, error) {
				return logoutResponse(v, cookieSecure)
			}},
		errors: map[string]errorAdapter{
			"json-error.v1":   jsonFailureResponse,
			"alipay-error.v1": alipayFailureResponse},
		access:  map[string]requestFactory{},
		before:  map[string]requestFactory{},
		headers: map[string]responseFactory{},
	}
	r.protocols = map[string]protocolCompiler{
		"dubbo": r.compileDubbo,
		"http":  r.compileHTTP}
	r.before["refresh-credential.v1"] = credentialFactory(prepareRefresh)
	r.before["logout-credentials.v1"] = credentialFactory(prepareLogout)
	r.access["refresh-credential.v1"] = credentialFactory(prepareRefresh)
	r.access["logout-credentials.v1"] = credentialFactory(prepareLogout)
	limit := func(raw json.RawMessage, rt route.Route) (requestStep, error) {
		var c struct {
			Name      string              `json:"name"`
			Subject   ratelimit.Subject   `json:"subject"`
			Algorithm ratelimit.Algorithm `json:"algorithm"`
			WindowMS  int                 `json:"windowMs"`
			Limit     int                 `json:"limit"`
		}
		if err := decodeConfig(raw, &c); err != nil {
			return nil, err
		}
		if c.Name == "" || strings.ContainsAny(c.Name, ": \t\r\n") || c.WindowMS < 1 || c.WindowMS > 86400000 || c.Limit < 1 {
			return nil, fmt.Errorf("限流参数非法")
		}
		if c.Subject != ratelimit.User && c.Subject != ratelimit.Phone {
			return nil, fmt.Errorf("未知限流主体")
		}
		if c.Subject == ratelimit.Phone && rt.Backend.Type != "dubbo" {
			return nil, fmt.Errorf("手机号限流需要已解析的 Dubbo DTO")
		}
		if c.Subject == ratelimit.User && rt.Access != route.Login && rt.Access != route.Admin {
			return nil, fmt.Errorf("用户限流需要 LOGIN/ADMIN")
		}
		if c.Algorithm != ratelimit.SlidingWindow && (c.Algorithm != ratelimit.Cooldown || c.Limit != 1) {
			return nil, fmt.Errorf("限流算法或参数非法")
		}
		rule := &ratelimit.Rule{Name: c.Name, Subject: c.Subject, Algorithm: c.Algorithm, Window: time.Duration(c.WindowMS) * time.Millisecond, Limit: c.Limit}
		return func(call *call) *requestFailure {
			return checkBusinessLimit(call.request.Context(), call.resolved, rule, call.caller.UserID, call.arguments, limiter)
		}, nil
	}
	r.before["rate-limit.v1"] = limit
	r.access["rate-limit.v1"] = func(raw json.RawMessage, rt route.Route) (requestStep, error) {
		var c struct {
			Subject string `json:"subject"`
		}
		_ = json.Unmarshal(raw, &c)
		if c.Subject != "user" {
			return nil, fmt.Errorf("access 阶段限流只能使用已确认的用户身份")
		}
		return limit(raw, rt)
	}
	r.headers["response-headers.v1"] = func(raw json.RawMessage) (responseStep, error) {
		var c struct {
			Set map[string]string `json:"set"`
		}
		if err := decodeConfig(raw, &c); err != nil {
			return nil, err
		}
		if len(c.Set) == 0 {
			return nil, fmt.Errorf("必须提供响应头 set")
		}
		for k, v := range c.Set {
			if !validHeader(k) || strings.ContainsAny(v, "\r\n") || protectedHeader(k) {
				return nil, fmt.Errorf("不允许配置响应头 %s", k)
			}
		}
		return func(h http.Header) {
			for k, v := range c.Set {
				h.Set(k, v)
			}
		}, nil
	}
	return r
}

// Compile 在配置生效前运行；返回值固定了该服务版本的路由和处理方案。
func (r *Registry) Compile(resolved route.ResolvedRoute) (http.Handler, error) {
	b, err := r.compile(resolved.Route)
	if err != nil {
		return nil, err
	}
	factory := r.protocols[resolved.Route.Backend.Type]
	if factory == nil {
		return nil, fmt.Errorf("未知后端协议 %s", resolved.Route.Backend.Type)
	}
	plan := &executionPlan{resolved: resolved, behavior: b}
	if err := factory(plan); err != nil {
		return nil, err
	}
	return plan, nil
}

func (r *Registry) compile(rt route.Route) (routeBehavior, error) {
	b := routeBehavior{buildFailureResponse: r.errors[rt.Behavior.ErrorAdapter]}
	if b.buildFailureResponse == nil {
		return b, fmt.Errorf("未知错误适配器: %s", rt.Behavior.ErrorAdapter)
	}
	for _, stage := range []struct {
		configs   []route.Component
		factories map[string]requestFactory
		out       *[]requestStep
	}{{rt.Behavior.Access, r.access, &b.access}, {rt.Behavior.BeforeInvoke, r.before, &b.beforeInvoke}} {
		for _, c := range stage.configs {
			factory := stage.factories[c.Name]
			if factory == nil {
				return b, fmt.Errorf("该阶段不支持组件 %s", c.Name)
			}
			step, err := factory(c.Config, rt)
			if err != nil {
				return b, fmt.Errorf("组件 %s: %w", c.Name, err)
			}
			*stage.out = append(*stage.out, step)
		}
	}
	for _, c := range rt.Behavior.Response {
		factory := r.headers[c.Name]
		if factory == nil {
			return b, fmt.Errorf("未知响应组件: %s", c.Name)
		}
		step, err := factory(c.Config)
		if err != nil {
			return b, err
		}
		b.response = append(b.response, step)
	}
	return b, nil
}

func decodeConfig(raw json.RawMessage, target any) error {
	if len(raw) == 0 || bytes.Equal(bytes.TrimSpace(raw), []byte("null")) {
		return fmt.Errorf("组件 config 必须是对象")
	}
	if len(bytes.TrimSpace(raw)) == 0 || bytes.TrimSpace(raw)[0] != '{' {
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

func credentialFactory(prepare func(*http.Request, *auth.Caller) *requestFailure) requestFactory {
	return func(raw json.RawMessage, rt route.Route) (requestStep, error) {
		if err := decodeConfig(raw, &struct{}{}); err != nil {
			return nil, err
		}
		if rt.Backend.Type != "dubbo" {
			return nil, fmt.Errorf("此凭证组件仅用于 Dubbo")
		}
		return func(c *call) *requestFailure {
			return prepare(c.request, &c.caller)
		}, nil
	}
}
