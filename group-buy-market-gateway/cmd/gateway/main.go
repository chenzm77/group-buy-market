package main

import (
	"context"
	"flag"
	"fmt"
	"log/slog"
	"net"
	"os"
	"os/signal"
	"syscall"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/httpapi"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/logging"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/nacos"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/ratelimit"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/rpc"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/telemetry"
)

// main 只负责组装：启动配置 -> Nacos -> 配置/路由表 -> Redis/Dubbo -> HTTP 接入。
// 这里没有 Spring 容器：需要哪些对象，就在 run 中创建，再通过函数参数传给使用者。
func main() {
	// Go 通常通过返回 error 表达失败，而不是抛异常；err == nil 表示成功。
	// if 前半段先调用 run，后半段判断结果；这里的 err 只在这个 if 内可见。
	if err := run(); err != nil {
		os.Exit(1)
	}
}

// run 把启动和资源释放放在同一个函数里；返回 main 后，main 才决定是否退出进程。
// defer 是“本函数退出时执行”，不是立即执行；多个 defer 按登记的相反顺序执行。
func run() (runErr error) {
	// flag.String 声明命令行参数，返回 *string；Parse 根据 -config xxx 填入值。
	// 后面 *bootstrapPath 是取指针指向的字符串，作为配置文件路径。
	bootstrapPath := flag.String("config", "configs/bootstrap.yaml", "本地启动配置路径")

	observabilityPath := flag.String("observability", "../deploy/observability/otel/gateway.yaml", "OTel 和日志启动配置路径")

	flag.Parse()

	observability, err := config.LoadObservability(*observabilityPath)
	if err != nil {
		slog.Error("读取网关可观测配置失败", "error", err)
		return err
	}

	bootstrap, err := config.LoadBootstrap(*bootstrapPath)
	if err != nil {
		return err
	}

	logs := logging.New(observability.Logging, observability.OTel)
	slog.SetDefault(logs.Logger)
	defer func() {
		// main 决定退出前，在 Appender 仍可用时记录失败，再排空日志。
		if runErr != nil {
			slog.Error("网关启动或运行失败", "error", runErr)
		}
		closeCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		if err := logs.Close(closeCtx); err != nil {
			fmt.Fprintln(os.Stderr, "网关 ES 日志退出刷新未完成")
		}
	}()

	// ctx 是 Go 的上下文；当前用于取消，后续 OTel 也使用 context.Context 传递追踪信息。
	// 收到 Ctrl+C/SIGTERM 后 ctx 被取消，HTTP 服务和后台路由同步器据此退出。
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	tracing, err := telemetry.New(ctx, observability.OTel)
	if err != nil {
		slog.Error("网关 OTel 初始化失败", "error", err)
		return err
	}
	defer func() {
		closeCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		if err := tracing.Close(closeCtx); err != nil {
			slog.Warn("关闭网关 OTel 未正常完成", "error", err)
		}
	}()

	// 第二步：创建一个共享的 Nacos 配置客户端，供普通配置读取和路由同步使用。
	configClient, err := nacos.NewConfigClient(bootstrap.Nacos)
	if err != nil {
		return err
	}
	defer configClient.Close()

	// 第三步：拉取 imports 指定的普通 YAML，合并成 settings。
	settings, err := config.Load(configClient, bootstrap.Imports)
	if err != nil {
		return err
	}

	// 第四步：创建路由器。Synchronizer 更新路由快照，HTTP 处理器通过它匹配路由。
	// 这种通过参数传入同一个对象的方式，就是显式依赖注入。
	router := route.NewRouter()

	// 只初始化部署声明的依赖。未启用的能力在快照装配时拒绝，避免上线后才发现。
	var sessions auth.SessionStore
	var limiter *ratelimit.Limiter
	if settings.Redis.Host != "" {
		redisClient, err := newRedisClient(ctx, settings.Redis)
		if err != nil {
			return err
		}
		defer redisClient.Close()
		sessions = auth.NewRedisSessionStore(redisClient)
		limiter = ratelimit.NewScoped(ratelimit.NewRedisStore(redisClient), settings.QuotaNamespace)
	}
	provider, err := httpapi.ProjectProvider(settings.Authentication, sessions)
	if err != nil {
		return err
	}
	var invoker httpapi.RPCInvoker
	var maintenance []func([]route.Manifest, time.Time)
	if settings.Dubbo.ApplicationName != "" {
		rpcClient, err := rpc.New(settings.Dubbo, bootstrap.Nacos)
		if err != nil {
			return err
		}
		defer func() {
			// 此时 serveHTTP 已经先完成 HTTP 关闭，再释放 Dubbo 的连接和后台设施。
			closeCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
			defer cancel()
			if err := rpcClient.Close(closeCtx); err != nil {
				slog.Warn("关闭 Dubbo 客户端未正常完成", "error", err)
			}
		}()

		invoker = rpcClient
		maintenance = append(maintenance, rpcClient.Reconcile)
	}
	discovery, err := nacos.NewHTTPDiscovery(bootstrap.Nacos)
	if err != nil {
		return err
	}
	defer discovery.Close()

	upstreams, err := httpapi.NewUpstreams(settings.HTTPUpstreams, discovery)
	if err != nil {
		return err
	}
	proxy := httpapi.NewHTTPProxy(upstreams)
	defer proxy.Close()

	registry := httpapi.NewRegistry(settings.CookieSecure, limiter, invoker, proxy)
	router.SetCompiler(registry.ProjectCompiler(settings))

	synchronizer, err := route.StartSynchronizer(ctx, configClient, router, bootstrap.CatalogDataID, bootstrap.TrafficDataID, slog.Default(), append(maintenance, discovery.Reconcile)...)
	if err != nil {
		return err
	}
	defer synchronizer.Close()

	// 第五步：必要配置及第一份路由表准备好之后，才开始接受 HTTP 连接。
	listener, err := net.Listen("tcp", settings.ListenAddress)
	if err != nil {
		return fmt.Errorf("创建网关监听器失败: %w", err)
	}
	defer listener.Close()

	slog.Info("网关开始监听", "address", listener.Addr().String())
	routingHandler := httpapi.NewGatewayRoutingHandler(router, provider)
	handler := telemetry.HTTP(routingHandler)

	// serveHTTP 在这里等待服务结束；退出时先停 Synchronizer，再关闭它依赖的 Nacos 客户端。
	if err := serveHTTP(ctx, listener, handler, proxy.Close); err != nil {
		return err
	}
	slog.Info("网关已停止")
	return nil
}
