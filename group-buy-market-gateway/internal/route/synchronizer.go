package route

import (
	"context"
	"fmt"
	"log/slog"
	"time"
)

// ConfigSource 是路由同步器需要的配置读取/监听能力，不要求它依赖具体 Nacos SDK 类型。
// *nacos.ConfigClient 方法齐全就能传进来，不需要在客户端类型上声明 implements。
type ConfigSource interface {
	Get(dataID string) (string, error)
	Listen(dataID string, onChange func()) error
	CancelListen(dataID string) error
}

// Synchronizer 是单写者：SDK 回调只发送合并通知，实际读取、校验、发布都在一处完成。
// 配置变更远少于请求，因此变更时重建完整索引，换取请求路径上的简单查表。
// “单写者”指启动时同步加载一次，之后只由 run 的一个 goroutine 负责持续更新。
type Synchronizer struct {
	maintenance   []func([]Manifest, time.Time)
	configSource  ConfigSource
	router        *Router
	catalogDataID string
	trafficDataID string
	logger        *slog.Logger
	subscriptions map[string]bool    // 已建立监听的 DataId 集合，不是路由数据。
	changed       chan struct{}      // 配置变化通知通道；只传信号，不传 JSON。
	cancel        context.CancelFunc // 一个可调用的取消函数，用于通知后台循环停止。
	done          chan struct{}      // 后台循环退出后关闭此通道，供 Close 等待。
}

// StartSynchronizer 先同步完成第一次读取，再启动后台 goroutine，然后才返回给 main。
// 返回成功意味着初始路由数据已经检查完，而不是“刚发起一个尚未完成的后台任务”。
func StartSynchronizer(parent context.Context, configSource ConfigSource, router *Router, catalogDataID, trafficDataID string, logger *slog.Logger, maintenance ...func([]Manifest, time.Time)) (*Synchronizer, error) {
	// 子 Context 会随 parent 取消，也能通过这里得到的 cancel 单独取消。
	ctx, cancel := context.WithCancel(parent)
	// &Synchronizer{...} 创建对象并取地址。make(chan struct{}, 1) 创建容量为 1 的通知通道。
	// struct{} 是没有字段的结构体；这里只需要表达“有事件”，不用携带其他数据。
	synchronizer := &Synchronizer{
		maintenance: maintenance, configSource: configSource, router: router, catalogDataID: catalogDataID, trafficDataID: trafficDataID, logger: logger,
		subscriptions: make(map[string]bool), changed: make(chan struct{}, 1), cancel: cancel, done: make(chan struct{}),
	}
	if err := synchronizer.subscribe(catalogDataID); err != nil {
		cancel()
		return nil, err
	}
	if err := synchronizer.subscribe(trafficDataID); err != nil {
		cancel()
		synchronizer.unsubscribeAll()
		return nil, err
	}
	if err := synchronizer.refresh(ctx); err != nil {
		cancel()
		synchronizer.unsubscribeAll()
		return nil, fmt.Errorf("首次加载网关路由: %w", err)
	}
	// go 关键字启动 goroutine；不会为每条路由都开一个更新协程。
	go synchronizer.run(ctx)
	return synchronizer, nil
}

// 先通知退出，再等待后台工作清理结束；所以 main 可以随后放心关闭 Nacos 客户端。
func (synchronizer *Synchronizer) Close() {
	synchronizer.cancel()
	// <- 是接收操作。done 没有发送数据；run 关闭 done 后，这里就会解除等待。
	<-synchronizer.done
}

func (synchronizer *Synchronizer) subscribe(dataID string) error {
	if synchronizer.subscriptions[dataID] {
		return nil
	}
	err := synchronizer.configSource.Listen(dataID, func() {
		// 不关闭 changed，取消监听后仍在途的回调也能安全结束。
		// SDK 调用这个闭包时，通过 synchronizer 通知后台循环。
		// 有 default 的 select 不会阻塞：通道有空位就发通知，满了则直接返回。
		// 满了说明已有一次刷新待处理；刷新会重新读最新内容，所以通知可以合并。
		select {
		case synchronizer.changed <- struct{}{}:
		default:
		}
	})
	if err != nil {
		return fmt.Errorf("监听 %s: %w", dataID, err)
	}
	synchronizer.subscriptions[dataID] = true
	return nil
}

// refresh：读目录和默认版本 -> 监听并读取所需契约 -> 发布新表 -> 移除多余监听。
// 每次取最新内容，不按回调携带的历史内容覆盖；HTTP 请求不走这条流程。
func (synchronizer *Synchronizer) refresh(ctx context.Context) error {
	if err := ctx.Err(); err != nil {
		return err
	}
	content, err := synchronizer.configSource.Get(synchronizer.catalogDataID)
	if err != nil {
		return fmt.Errorf("读取接口总目录: %w", err)
	}
	catalog, err := ParseCatalog(content)
	if err != nil {
		return err
	}
	content, err = synchronizer.configSource.Get(synchronizer.trafficDataID)
	if err != nil {
		return fmt.Errorf("读取流量配置: %w", err)
	}
	traffic, err := ParseTraffic(content)
	if err != nil {
		return fmt.Errorf("解析流量配置: %w", err)
	}
	desiredSubscriptions := map[string]bool{synchronizer.catalogDataID: true, synchronizer.trafficDataID: true}
	manifests, err := loadTargets(ctx, catalog, traffic, func(id string) (string, error) {
		desiredSubscriptions[id] = true
		// 先订阅再读取，覆盖启动期间的变化。
		if err := synchronizer.subscribe(id); err != nil {
			return "", err
		}
		return synchronizer.configSource.Get(id)
	})
	if err != nil {
		return err
	}
	if err := ctx.Err(); err != nil {
		return err
	}
	if err := synchronizer.router.replace(catalog, manifests, traffic); err != nil {
		return err
	}
	// 新表成功生效后，再撤销不再使用的清单订阅，避免失败更新破坏旧订阅。
	for dataID := range synchronizer.subscriptions {
		if !desiredSubscriptions[dataID] {
			if err := synchronizer.configSource.CancelListen(dataID); err != nil {
				synchronizer.logger.Warn("取消已移除服务的路由监听失败", "dataId", dataID, "error", err)
				continue
			}
			delete(synchronizer.subscriptions, dataID)
		}
	}
	synchronizer.reconcile()
	versions, routes := synchronizer.router.Summary()
	synchronizer.logger.Info("网关路由快照已加载", "trafficSha256", TrafficDigest(content), "registeredVersions", versions, "activeVersions", len(manifests), "defaultRoutes", routes, "enabledServices", len(traffic.Services))
	return nil
}

// run 是后台 goroutine 的主体，不是另一个“线程框架”。循环等待通知后做一次 refresh。
func (synchronizer *Synchronizer) run(ctx context.Context) {
	// defer 逆序执行：先清理计时器和订阅，最后关闭 done，告诉 Close 清理已完成。
	defer close(synchronizer.done)
	defer synchronizer.unsubscribeAll()
	// 与快照编译串行，避免刚建立的订阅在发布前被回收。无需轮询 Nacos。
	maintenance := time.NewTicker(time.Minute)
	defer maintenance.Stop()
	// <-chan 表示只能从这个变量接收。retry 初始为 nil，select 不会选择 nil 通道分支。
	// 只有更新失败时才接入 timer.C；正常情况下没有定时轮询 Nacos。
	var retry <-chan time.Time
	var timer *time.Timer
	// defer 后面的匿名函数在退出时读取 timer，关闭最后一个仍可能存在的计时器。
	defer func() {
		if timer != nil {
			timer.Stop()
		}
	}()
	for {
		// 三个唤醒来源：退出信号、Nacos 变化通知、失败后的重试计时器。
		// 没有任何事件时 select 会挂起 goroutine，不会空转占 CPU。
		select {
		case <-ctx.Done():
			return
		case <-maintenance.C:
			synchronizer.reconcile()
			continue
		case <-synchronizer.changed:
		case <-retry:
		}
		// 新通知也可以提前触发重试，因此开始一次刷新前先停掉旧重试计时器。
		if timer != nil {
			timer.Stop()
		}
		retry = nil
		if err := synchronizer.refresh(ctx); err != nil {
			if ctx.Err() != nil {
				return
			}
			synchronizer.logger.Warn("路由更新未生效，保留上一份有效快照，5 秒后重试", "error", err)
			timer = time.NewTimer(5 * time.Second)
			retry = timer.C
		}
	}
}

// 只解除本实例建立的监听，不修改或删除 Nacos 中的任何配置。
func (synchronizer *Synchronizer) unsubscribeAll() {
	for dataID := range synchronizer.subscriptions {
		if err := synchronizer.configSource.CancelListen(dataID); err != nil {
			synchronizer.logger.Warn("取消路由监听失败", "dataId", dataID, "error", err)
		}
	}
}

func (synchronizer *Synchronizer) reconcile() {
	snapshot := synchronizer.router.current.Load()
	active := make([]Manifest, 0, len(snapshot.compiled))
	for target := range snapshot.compiled {
		active = append(active, snapshot.manifests[manifestDataID(target.ServiceName, target.ServiceVersion)])
	}
	now := time.Now()
	for _, maintain := range synchronizer.maintenance {
		maintain(active, now)
	}
}
