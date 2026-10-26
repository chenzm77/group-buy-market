package main

import (
	"context"
	"fmt"
	"log/slog"
	"net"
	"os"
	"os/signal"
	"syscall"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/server"
)

// main 是网关启动入口，后续在这里组装组件并启动服务。
func main() {
	fmt.Println("group-buy-market-gateway 项目骨架已就绪")

}
func run() error {
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	listener, err := net.Listen("tcp", ":8080")
	if err != nil {
		return fmt.Errorf("创建网关监听器失败: %w", err)
	}
	defer listener.Close()

	slog.Info("网关开始监听", "address", listener.Addr().String())
	if err := server.Serve(ctx, listener); err != nil {
		return err
	}
	slog.Info("网关已停止")
	return nil
}
