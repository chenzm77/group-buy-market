// Package server 提供网关的 HTTP 接入层，暂不包含路由和业务处理。
package server

import (
	"context"
	"errors"
	"fmt"
	"net"
	"net/http"
	"time"
)

// Serve 接管监听器，由 net/http 负责 accept、连接 goroutine 和 HTTP 协议处理。
// ctx 取消时停止接入新连接，并等待正在处理的请求结束；退出时关闭监听器。
func Serve(ctx context.Context, listener net.Listener) error {
	httpServer := &http.Server{
		Handler:           http.HandlerFunc(handleRequest),
		ReadHeaderTimeout: 5 * time.Second,
		IdleTimeout:       60 * time.Second,
	}

	serveResult := make(chan error, 1)
	go func() {
		serveResult <- httpServer.Serve(listener)
	}()

	select {
	case err := <-serveResult:
		return fmt.Errorf("HTTP 接入服务停止: %w", err)
	case <-ctx.Done():
		// 请求关闭服务的 ctx 已经取消，关闭过程需要独立的等待期限。
	}

	shutdownCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	if err := httpServer.Shutdown(shutdownCtx); err != nil {
		// 等待超时等情况下，尽力关闭剩余连接，不让进程无限等待。
		_ = httpServer.Close()
		return fmt.Errorf("关闭 HTTP 接入服务失败: %w", err)
	}

	if err := <-serveResult; !errors.Is(err, http.ErrServerClosed) {
		return fmt.Errorf("HTTP 接入服务停止: %w", err)
	}
	return nil
}

func handleRequest(w http.ResponseWriter, _ *http.Request) {
	// 仅表示 HTTP 接入已打通；路由、鉴权、参数转换和 Dubbo 调用后续再接。
	w.WriteHeader(http.StatusNotImplemented)
}
