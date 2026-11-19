package httpapi

import (
	"context"
	"errors"
	"fmt"
	"net/http"
	"net/http/httputil"
	"net/url"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"go.opentelemetry.io/contrib/instrumentation/net/http/otelhttp"
)

var errGatewayStopping = errors.New("gateway stopping")

// HTTPResolver 只负责实例发现；必须按服务版本过滤，不能回退其他版本。
type HTTPResolver interface {
	Prepare(serviceName string) error
	Resolve(ctx context.Context, serviceName, serviceVersion string) ([]string, error)
}

// HTTPProxy 转发 HTTP 请求并管理共享连接和长连接的关闭。
type HTTPProxy struct {
	transport *http.Transport
	traced    http.RoundTripper
	resolver  HTTPResolver
	next      atomic.Uint64
	mu        sync.Mutex
	closing   bool
	active    map[uint64]context.CancelFunc
}

func NewHTTPProxy(resolver HTTPResolver) *HTTPProxy {
	t := http.DefaultTransport.(*http.Transport).Clone()
	t.Proxy = nil
	t.DisableCompression = true
	t.MaxIdleConns = 256
	t.MaxIdleConnsPerHost = 32
	t.MaxConnsPerHost = 128
	t.IdleConnTimeout = 60 * time.Second
	return &HTTPProxy{transport: t, traced: otelhttp.NewTransport(t), resolver: resolver, active: make(map[uint64]context.CancelFunc)}
}
func (p *HTTPProxy) Close() {
	p.mu.Lock()
	p.closing = true
	for _, cancel := range p.active {
		cancel()
	}
	p.mu.Unlock()
	p.transport.CloseIdleConnections()
}

func (p *HTTPProxy) serve(w http.ResponseWriter, c *call, b routeBehavior) {
	r, backend := c.request, c.resolved.Route.Backend.HTTP
	reject := func(f *requestFailure) {
		if result := b.reject(r.Context(), f); result != nil {
			writeResponse(w, *result)
		}
	}
	upgrade := strings.EqualFold(r.Header.Get("Upgrade"), "websocket")
	if backend.Mode == "websocket" {
		if !upgrade || r.Method != "GET" {
			reject(fail(400, "WEBSOCKET_REQUIRED", "接口需要 WebSocket 握手"))
			return
		}
	} else if r.Header.Get("Upgrade") != "" {
		reject(fail(400, "UPGRADE_NOT_ALLOWED", "接口不允许协议升级"))
		return
	}
	if _, err := url.ParseQuery(r.URL.RawQuery); err != nil {
		reject(fail(400, "INVALID_ARGUMENT", "查询参数格式不正确"))
		return
	}
	ctx, cancel := context.WithCancelCause(r.Context())
	defer cancel(context.Canceled)
	timeout := time.Duration(backend.TimeoutMS) * time.Millisecond
	// 普通请求覆盖完整传输；长连接只限制建立响应前的阶段。
	timer := time.AfterFunc(timeout, func() { cancel(context.DeadlineExceeded) })
	if backend.Mode == "request" {
		// context 取消上游；写期限同时约束慢客户端的响应传输。
		controller := http.NewResponseController(w)
		_ = controller.SetWriteDeadline(time.Now().Add(timeout))
		defer controller.SetWriteDeadline(time.Time{})
	}
	defer timer.Stop()
	id := p.next.Add(1)
	p.mu.Lock()
	if p.closing {
		p.mu.Unlock()
		reject(fail(503, "GATEWAY_STOPPING", "网关正在停止"))
		return
	}
	if backend.Mode != "request" {
		p.active[id] = func() { cancel(errGatewayStopping) }
	}
	p.mu.Unlock()
	defer func() { p.mu.Lock(); delete(p.active, id); p.mu.Unlock() }()
	endpoints, err := p.resolver.Resolve(ctx, c.resolved.ServiceName, c.resolved.ServiceVersion)
	if err != nil {
		reject(fail(503, "HTTP_DISCOVERY_FAILED", "目标服务不可用"))
		return
	}
	if len(endpoints) == 0 {
		reject(fail(503, "HTTP_NO_INSTANCE", "目标版本没有可用实例"))
		return
	}
	target, err := url.Parse(endpoints[(id-1)%uint64(len(endpoints))])
	if err != nil {
		reject(fail(503, "HTTP_TARGET_INVALID", "目标配置不可用"))
		return
	}
	proxy := &httputil.ReverseProxy{
		Transport: p.traced,
		Rewrite: func(pr *httputil.ProxyRequest) {
			pr.SetURL(target)
			targetPath, _ := url.ParseRequestURI(backend.Path)
			pr.Out.URL.Path, pr.Out.URL.RawPath = targetPath.Path, targetPath.RawPath
			pr.Out.Host = target.Host
			// 不信任公网自报的身份与转发头；只注入本次认证确认的身份。
			for key := range pr.Out.Header {
				if strings.HasPrefix(strings.ToLower(key), "x-gbm-") {
					pr.Out.Header.Del(key)
				}
			}
			pr.SetXForwarded()
			if c.caller.UserID > 0 {
				pr.Out.Header.Set("X-Gbm-User-Id", strconv.FormatInt(c.caller.UserID, 10))
				pr.Out.Header.Set("X-Gbm-Role", c.caller.Role)
				pr.Out.Header.Set("X-Gbm-Phone", c.caller.Phone)
			}
		},
		ModifyResponse: func(resp *http.Response) error {
			if backend.Mode == "stream" || backend.Mode == "websocket" && resp.StatusCode == http.StatusSwitchingProtocols {
				timer.Stop()
			}
			b.headers(resp.Header)
			// 选版依赖 Cookie 时不能被后端响应的缓存头覆盖。
			if strings.Contains(w.Header().Get("Cache-Control"), "private") {
				resp.Header.Set("Cache-Control", "private, no-store")
				resp.Header.Add("Vary", "Cookie")
			}
			return nil
		},
		ErrorHandler: func(_ http.ResponseWriter, _ *http.Request, err error) {
			if r.Context().Err() != nil {
				return
			}
			if errors.Is(context.Cause(ctx), errGatewayStopping) {
				reject(fail(503, "GATEWAY_STOPPING", "网关正在停止"))
				return
			}
			if errors.Is(context.Cause(ctx), context.DeadlineExceeded) || errors.Is(err, context.DeadlineExceeded) {
				reject(fail(504, "HTTP_TIMEOUT", "目标服务响应超时"))
				return
			}
			reject(fail(502, "HTTP_UPSTREAM_FAILED", "目标服务调用失败"))
		},
	}
	if backend.Mode == "stream" {
		proxy.FlushInterval = -1
	}
	proxy.ServeHTTP(w, r.WithContext(ctx))
}

func (r *Registry) compileHTTP(p *executionPlan) error {
	rt := p.resolved.Route
	if rt.Backend.HTTP == nil || rt.Backend.Dubbo != nil {
		return fmt.Errorf("HTTP 配置缺失或混用协议")
	}
	if rt.Behavior.RequestAdapter != "http-forward.v1" || rt.Behavior.ResponseAdapter != "http-forward.v1" {
		return fmt.Errorf("HTTP 后端必须使用 http-forward.v1")
	}
	if rt.Backend.HTTP.Mode == "websocket" && rt.HTTPMethod != http.MethodGet {
		return fmt.Errorf("WebSocket 入口必须使用 GET")
	}
	proxy := r.proxy
	if proxy == nil || proxy.resolver == nil {
		return fmt.Errorf("HTTP 实例发现尚未配置")
	}
	if err := proxy.resolver.Prepare(p.resolved.ServiceName); err != nil {
		return fmt.Errorf("订阅 HTTP 服务 %s: %w", p.resolved.ServiceName, err)
	}
	p.execute = func(w http.ResponseWriter, c *call) {
		if failure := steps(p.behavior.beforeInvoke, c); failure != nil {
			p.reject(w, c.request, failure)
			return
		}
		proxy.serve(w, c, p.behavior)
	}
	return nil
}
