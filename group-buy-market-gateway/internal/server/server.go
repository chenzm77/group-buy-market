// Package server 提供 HTTP 接入和固定路由查找，尚未执行鉴权或 RPC 调用。
package server

import (
	"context"
	"errors"
	"fmt"
	"net"
	"net/http"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// Serve 接管监听器，由 net/http 负责 accept、连接 goroutine 和 HTTP 协议处理。
// ctx 取消时停止接入新连接，并等待正在处理的请求结束；退出时关闭监听器。
func Serve(ctx context.Context, listener net.Listener, handler http.Handler) error {
	// http.Server 是标准库提供的服务器；我们给它监听器和处理器，不手写 HTTP 解码。
	httpServer := &http.Server{
		Handler:           handler,
		ReadHeaderTimeout: 5 * time.Second,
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

// NewHandler 返回一个处理器；调用本函数时并没有收到 HTTP 请求。
// 匿名函数捕获 routes，后续 net/http 为每个请求调用它时，就能查同一个共享 Store。
func NewHandler(routes RouteLookup) http.Handler {
	// HandlerFunc 是适配器：把普通 func(ResponseWriter, *Request) 变成 http.Handler。
	// 这个 HandlerFunc(...) 是类型转换，不是现在执行里面的函数。
	return http.HandlerFunc(func(w http.ResponseWriter, request *http.Request) {
		// URL.Path 不包含 ? 后的查询参数；HTTP 方法也是 key 的一部分。
		// 暂时只关心是否存在，具体 Entry 用 _ 丢弃，后续 RPC 阶段再使用它。
		if _, found := routes.Lookup(request.Method, request.URL.Path); !found {
			w.WriteHeader(http.StatusNotFound)
			return
		}
		// 已知接口仍不执行：鉴权、参数转换、RPC 和响应处理留给后续步骤。
		// 不向公网返回内部 RPC 元数据，也不把“找到路由”误当作鉴权成功。
		w.WriteHeader(http.StatusNotImplemented)
	})
}
