package httpapi

import (
	"context"
	"errors"
	"math/rand/v2"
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
	transport := http.DefaultTransport.(*http.Transport).Clone()
	transport.Proxy = nil
	transport.DisableCompression = true
	transport.MaxIdleConns = 256
	transport.MaxIdleConnsPerHost = 32
	transport.MaxConnsPerHost = 128
	transport.IdleConnTimeout = 60 * time.Second
	return &HTTPProxy{transport: transport, traced: otelhttp.NewTransport(transport), resolver: resolver, active: make(map[uint64]context.CancelFunc)}
}
func (httpProxy *HTTPProxy) Close() {
	httpProxy.mu.Lock()
	httpProxy.closing = true
	for _, cancel := range httpProxy.active {
		cancel()
	}
	httpProxy.mu.Unlock()
	httpProxy.transport.CloseIdleConnections()
}

func (httpProxy *HTTPProxy) serve(w http.ResponseWriter, routeRequest *routeRequest, behavior compiledBehavior) {
	httpRequest, backend := routeRequest.request, routeRequest.resolved.Route.Backend.HTTP
	reject := func(failure *requestFailure) {
		if result := behavior.reject(httpRequest.Context(), failure); result != nil {
			writeResponse(w, *result)
		}
	}
	upgrade := strings.EqualFold(httpRequest.Header.Get("Upgrade"), "websocket")
	if backend.Mode == "websocket" {
		if !upgrade || httpRequest.Method != "GET" {
			reject(fail(400, "WEBSOCKET_REQUIRED", "接口需要 WebSocket 握手"))
			return
		}
	} else if httpRequest.Header.Get("Upgrade") != "" {
		reject(fail(400, "UPGRADE_NOT_ALLOWED", "接口不允许协议升级"))
		return
	}
	if _, err := url.ParseQuery(httpRequest.URL.RawQuery); err != nil {
		reject(fail(400, "INVALID_ARGUMENT", "查询参数格式不正确"))
		return
	}
	ctx, cancel := context.WithCancelCause(httpRequest.Context())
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
	id := httpProxy.next.Add(1)
	httpProxy.mu.Lock()
	if httpProxy.closing {
		httpProxy.mu.Unlock()
		reject(fail(503, "GATEWAY_STOPPING", "网关正在停止"))
		return
	}
	if backend.Mode != "request" {
		httpProxy.active[id] = func() { cancel(errGatewayStopping) }
	}
	httpProxy.mu.Unlock()
	defer func() { httpProxy.mu.Lock(); delete(httpProxy.active, id); httpProxy.mu.Unlock() }()
	endpoints, err := httpProxy.resolver.Resolve(ctx, routeRequest.resolved.ServiceName, routeRequest.resolved.ServiceVersion)
	if err != nil {
		reject(fail(503, "HTTP_DISCOVERY_FAILED", "目标服务不可用"))
		return
	}
	if len(endpoints) == 0 {
		reject(fail(503, "HTTP_NO_INSTANCE", "目标版本没有可用实例"))
		return
	}
	target, err := url.Parse(endpoints[rand.IntN(len(endpoints))])
	if err != nil {
		reject(fail(503, "HTTP_TARGET_INVALID", "目标配置不可用"))
		return
	}
	reverseProxy := &httputil.ReverseProxy{
		Transport: httpProxy.traced,
		Rewrite: func(proxyRequest *httputil.ProxyRequest) {
			proxyRequest.SetURL(target)
			targetPath, _ := url.ParseRequestURI(backend.Path)
			proxyRequest.Out.URL.Path, proxyRequest.Out.URL.RawPath = targetPath.Path, targetPath.RawPath
			proxyRequest.Out.Host = target.Host
			// 不信任公网自报的身份与转发头；只注入本次认证确认的身份。
			for key := range proxyRequest.Out.Header {
				if strings.HasPrefix(strings.ToLower(key), "x-gbm-") {
					proxyRequest.Out.Header.Del(key)
				}
			}
			// 保留业务 Cookie，平台凭证只允许认证适配器处理。
			cookies := proxyRequest.Out.Cookies()
			proxyRequest.Out.Header.Del("Cookie")
			for _, cookie := range cookies {
				if !platformCookie(cookie.Name) {
					proxyRequest.Out.AddCookie(cookie)
				}
			}
			proxyRequest.SetXForwarded()
			if routeRequest.session != nil {
				proxyRequest.Out.Header.Set("X-Gbm-User-Id", strconv.FormatInt(routeRequest.session.UserID, 10))
				proxyRequest.Out.Header.Set("X-Gbm-Role", routeRequest.session.Role)
			}
		},
		ModifyResponse: func(upstreamResponse *http.Response) error {
			if backend.Mode == "stream" || backend.Mode == "websocket" && upstreamResponse.StatusCode == http.StatusSwitchingProtocols {
				timer.Stop()
			}
			// 普通 HTTP 后端不能签发或覆盖平台凭证。
			values := upstreamResponse.Header.Values("Set-Cookie")
			upstreamResponse.Header.Del("Set-Cookie")
			for _, value := range values {
				cookie, err := http.ParseSetCookie(value)
				if err == nil && !platformCookie(cookie.Name) {
					upstreamResponse.Header.Add("Set-Cookie", value)
				}
			}
			behavior.applyResponsePlugins(upstreamResponse.Header)
			// 选版依赖 Cookie 时不能被后端响应的缓存头覆盖。
			if strings.Contains(w.Header().Get("Cache-Control"), "private") {
				upstreamResponse.Header.Set("Cache-Control", "private, no-store")
				upstreamResponse.Header.Add("Vary", "Cookie")
			}
			return nil
		},
		ErrorHandler: func(_ http.ResponseWriter, _ *http.Request, err error) {
			if httpRequest.Context().Err() != nil {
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
		reverseProxy.FlushInterval = -1
	}
	reverseProxy.ServeHTTP(w, httpRequest.WithContext(ctx))
}

func platformCookie(name string) bool {
	return strings.EqualFold(name, "sessionId") || strings.EqualFold(name, "refreshToken")
}
