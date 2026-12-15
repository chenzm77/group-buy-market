package main

import (
	"context"
	"errors"
	"fmt"
	"net"
	"net/http"
	"time"
)

// serveHTTP 接管监听器，由 net/http 负责 accept、连接 goroutine 和 HTTP 协议处理。
// ctx 取消时停止接入新连接，并等待正在处理的请求结束；退出时关闭监听器。
func serveHTTP(ctx context.Context, listener net.Listener, handler http.Handler, closeLongConnections ...func()) error {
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
	for _, closeConnections := range closeLongConnections {
		closeConnections()
	}
	// 预留下单路由 10 秒的调用预算和鉴权、响应写回时间。
	shutdownCtx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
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
