// Package server 提供 HTTP 接入、路由查找、身份前处理和 RPC 转发。
package server

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"net"
	"net/http"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/ratelimit"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// Serve 接管监听器，由 net/http 负责 accept、连接 goroutine 和 HTTP 协议处理。
// ctx 取消时停止接入新连接，并等待正在处理的请求结束；退出时关闭监听器。
func Serve(ctx context.Context, listener net.Listener, handler http.Handler) error {
	// http.Server 是标准库提供的服务器；我们给它监听器和处理器，不手写 HTTP 解码。
	httpServer := &http.Server{
		Handler:           handler,
		ReadHeaderTimeout: 5 * time.Second,
		ReadTimeout:       15 * time.Second, // 包含请求体，避免慢速 Body 一直占住请求 goroutine。
		IdleTimeout:       60 * time.Second,
	}

	// Serve 会阻塞到服务器停止，所以放进一个 goroutine；当前 goroutine 留着接收退出信号。
	// 容量为 1 的 channel 保存最终结果，即使当前还没开始接收，发送方也能退出。
	serveResult := make(chan error, 1)
	go func() {
		serveResult <- httpServer.Serve(listener)
	}()

	// 等待“服务器自己结束”或“外部要求停机”，哪个先发生就处理哪个。
	select {
	case err := <-serveResult:
		return fmt.Errorf("HTTP 接入服务停止: %w", err)
	case <-ctx.Done():
		// 请求关闭服务的 ctx 已经取消，关闭过程需要独立的等待期限。
	}

	// 原 ctx 已取消，不能直接拿它等待优雅关闭，否则关闭等待会立刻结束。
	shutdownCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	if err := httpServer.Shutdown(shutdownCtx); err != nil {
		// 等待超时等情况下，尽力关闭剩余连接，不让进程无限等待。
		_ = httpServer.Close()
		return fmt.Errorf("关闭 HTTP 接入服务失败: %w", err)
	}

	// Shutdown 后 Serve 正常返回的错误是 ErrServerClosed，不把它当作运行故障。
	if err := <-serveResult; !errors.Is(err, http.ErrServerClosed) {
		return fmt.Errorf("HTTP 接入服务停止: %w", err)
	}
	return nil
}

// HTTP 层只需要查路由，不需要知道 Nacos 或更新机制；*route.Store 自然满足这个接口。
type RouteLookup interface {
	Lookup(method, path string) (route.Entry, bool)
}

// Invoker 是 HTTP 层对 RPC 的需求，不直接依赖 Dubbo SDK；测试可传入替身。
type Invoker interface {
	Invoke(context.Context, route.Entry, []any) (any, error)
}

// NewHandler 返回一个处理器；调用本函数时并没有收到 HTTP 请求。
// 匿名函数捕获 routes，后续 net/http 为每个请求调用它时，就能查同一个共享 Store。
func NewHandler(routes RouteLookup, invoker Invoker, identities *auth.Authenticator, limits *ratelimit.Limiter) http.Handler {
	// HandlerFunc 是适配器：把普通 func(ResponseWriter, *Request) 变成 http.Handler。
	// 这个 HandlerFunc(...) 是类型转换，不是现在执行里面的函数。
	return http.HandlerFunc(func(w http.ResponseWriter, request *http.Request) {
		// URL.Path 不包含 ? 后的查询参数；HTTP 方法也是 key 的一部分。
		entry, found := routes.Lookup(request.Method, request.URL.Path)
		if !found {
			w.WriteHeader(http.StatusNotFound)
			return
		}
		// 先做身份与权限前处理，RPC 和后续响应处理不再重复查询路由。
		rpcContext, failure := prepareRequest(request, entry, identities)
		if failure != nil {
			if request.Context().Err() != nil {
				return
			}
			if failure.status >= 500 {
				slog.Warn("网关身份前处理不可用", "path", entry.Route.Path, "code", failure.code)
			}
			writeError(w, failure.status, failure.code, failure.info)
			return
		}
		// 前处理已具备，不代表专用响应也已完成。暂不执行这些有副作用的 RPC。
		if requiresSpecialHandling(entry) {
			// 登录规则已定义，但关闭中的接口不消耗额度。完成 Cookie 后处理后再解除保护。
			w.WriteHeader(http.StatusNotImplemented)
			return
		}
		arguments, err := requestArguments(request, entry)
		if err != nil {
			var tooLarge *http.MaxBytesError
			switch {
			case errors.As(err, &tooLarge):
				writeError(w, http.StatusRequestEntityTooLarge, "PAYLOAD_TOO_LARGE", "请求体不能超过 1 MiB")
			case errors.Is(err, errJSONContentType):
				writeError(w, http.StatusUnsupportedMediaType, "UNSUPPORTED_MEDIA_TYPE", "请求体必须使用 application/json")
			case errors.Is(err, errAlipayContentType):
				writeError(w, http.StatusUnsupportedMediaType, "UNSUPPORTED_MEDIA_TYPE", errAlipayContentType.Error())
			default:
				writeError(w, http.StatusBadRequest, "INVALID_ARGUMENT", "请求参数格式不正确")
			}
			return
		}
		// 使用同一份 arguments，不为取得手机号重复读取 Body。拒绝时绝不进入 RPC。
		if !allowBusinessRequest(w, rpcContext, entry, arguments, limits) {
			return
		}
		value, err := invoker.Invoke(rpcContext, entry, arguments)
		if err != nil {
			if errors.Is(err, context.Canceled) {
				return
			}
			slog.Warn("网关 RPC 调用失败", "path", entry.Route.Path, "method", entry.Route.MethodName, "error", err)
			if errors.Is(err, context.DeadlineExceeded) {
				writeError(w, http.StatusGatewayTimeout, "RPC_TIMEOUT", "服务响应超时")
			} else {
				// 暂不猜测 Java 业务异常。code/category 的跨语言适配下一步独立完成；
				// 当前任何 RPC 失败都不能冒充 200，也不把异常堆栈直接交给浏览器。
				writeError(w, http.StatusBadGateway, "RPC_FAILED", "服务调用失败")
			}
			return
		}
		if err := writeResult(w, value); err != nil {
			slog.Error("网关响应编码失败", "path", entry.Route.Path, "error", err)
			writeError(w, http.StatusBadGateway, "INVALID_RPC_RESPONSE", "服务响应格式不支持")
		}
	})
}

// 专用响应尚未实现，暂时保留关闭状态；前处理已经独立接入。
// 按 RPC 身份判断，避免同一方法换一个 HTTP 路径就意外绕过此保护。
func requiresSpecialHandling(entry route.Entry) bool {
	switch entry.Route.InterfaceName {
	case authInterface:
		switch entry.Route.MethodName {
		case "login", "refresh", "logout":
			return true // 前处理已接入；设置/清理响应 Cookie 仍未实现。
		}
	}
	return isAlipayNotify(entry) // 表单参数解析已准备，纯文本确认及专用错误响应尚未实现。
}
