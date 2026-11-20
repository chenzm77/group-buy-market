// Package rpc 把 Route 变成 Dubbo 泛化调用，不负责 HTTP、登录或业务判断。
package rpc

import (
	"context"
	"errors"
	"fmt"
	"sync"
	"time"

	"dubbo.apache.org/dubbo-go/v3/common/constant"
	"dubbo.apache.org/dubbo-go/v3/filter/generic"
	hessian "github.com/apache/dubbo-go-hessian2"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
	"go.opentelemetry.io/otel/codes"
)

// referenceKey 表达“哪个应用提供的哪个 RPC 接口”。不包含方法名和 HTTP 路径：
// 一个接口的多个方法共享引用；group/version 或提供应用变了，才需要另一份引用。
// 协议、序列化方式、注册中心在本 Client 内固定，因此不必重复放进每一个 key。
type referenceKey struct {
	ServiceName   string
	InterfaceName string
	Group         string
	Version       string
}

// referenceState 保存一次引用创建的完成信号、结果和错误；并发请求共享这份状态。
type referenceState struct {
	ready   chan struct{} // 关闭表示创建结束；并发首次访问等待同一次创建。
	service *generic.GenericService
	err     error
}

type referenceFactory func(referenceKey) (*generic.GenericService, error)

// Client 长期持有泛化引用。缓存的是客户端调用入口，不是某个服务实例的 IP。
// 实例上下线由 Dubbo-go 处理；引用保留到网关退出，路由删除后不会再被 HTTP 层调用。
type Client struct {
	mu         sync.Mutex
	references map[referenceKey]*referenceState
	create     referenceFactory
	timeout    time.Duration
}

func newClient(timeout time.Duration, create referenceFactory) *Client {
	return &Client{references: make(map[referenceKey]*referenceState), create: create, timeout: timeout}
}

// Invoke 的输入来自已经命中的可信 Route；HTTP 客户端不能自行指定接口名或 Java 类型。
// 在 SDK 调用边界把鉴权结果、原始凭证和追踪信息写入 Dubbo attachment。
func (client *Client) Invoke(ctx context.Context, resolvedRoute route.ResolvedRoute, arguments []any, session *auth.Session, cookieSessionID, refreshToken string) (any, error) {
	if err := ctx.Err(); err != nil {
		return nil, err
	}
	if len(arguments) != len(resolvedRoute.Route.Backend.Dubbo.ParameterTypes) {
		return nil, errors.New("RPC 参数数量与路由契约不一致")
	}
	ctx, cancel := context.WithTimeout(ctx, client.timeout)
	defer cancel()
	key := referenceKey{resolvedRoute.ServiceName, resolvedRoute.Route.Backend.Dubbo.InterfaceName, resolvedRoute.Route.Backend.Dubbo.DubboGroup, resolvedRoute.Route.Backend.Dubbo.DubboVersion}
	service, err := client.getReference(ctx, key)
	if err != nil {
		return nil, err
	}
	if err := ctx.Err(); err != nil {
		return nil, err
	}

	// dubbo 协议的同步等待使用 SDK 自己的超时，不单靠 Go context 取消。
	// 把首次创建引用已经花掉的时间扣除，剩余期限传给 SDK；不另开 goroutine 假装取消 RPC。
	deadline, _ := ctx.Deadline()
	remaining := time.Until(deadline)
	if remaining < time.Millisecond {
		return nil, context.DeadlineExceeded
	}

	attachments := requestAttachments(ctx, session, cookieSessionID, refreshToken)

	ctx, span := startRPCSpan(ctx, resolvedRoute, attachments)
	defer span.End() // 同步 SDK 在收到结果或超时后返回；覆盖真正的整段 RPC 等待。

	attachments[constant.TimeoutKey] = remaining.String()

	ctx = context.WithValue(ctx, constant.AttachmentKey, attachments)

	args := make([]hessian.Object, len(arguments))
	for index, argument := range arguments {
		args[index] = argument
	}

	// 零参数也传非 nil 的空类型列表，在线上表达 String[0] 而不是 null。
	parameterTypes := make([]string, len(resolvedRoute.Route.Backend.Dubbo.ParameterTypes))

	copy(parameterTypes, resolvedRoute.Route.Backend.Dubbo.ParameterTypes)

	value, err := service.Invoke(ctx, resolvedRoute.Route.Backend.Dubbo.MethodName, parameterTypes, args)

	if err != nil || ctx.Err() != nil {
		span.SetStatus(codes.Error, "RPC 调用失败")
	}
	if ctx.Err() != nil {
		return nil, ctx.Err()
	}
	// errors.go 已注册公共异常映射，保留 *apperror.AppException 的动态类型和字段。
	// 网络/发现等错误也原样保留，由 HTTP 层区分；不包装成成功的 Result。
	return value, err
}

func (client *Client) getReference(ctx context.Context, key referenceKey) (*generic.GenericService, error) {
	client.mu.Lock()
	if existing, found := client.references[key]; found {
		client.mu.Unlock()
		select {
		case <-existing.ready:
			return existing.service, existing.err
		case <-ctx.Done():
			return nil, ctx.Err()
		}
	}
	pending := &referenceState{ready: make(chan struct{})}
	client.references[key] = pending
	client.mu.Unlock()
	// 网络初始化不持有缓存锁：另一个接口的已缓存引用可以照常被调用。
	pending.service, pending.err = client.create(key)
	client.mu.Lock()
	if pending.err != nil {
		// 创建失败不永久缓存。下一次请求仍然可以重新建立引用。
		delete(client.references, key)
		pending.err = fmt.Errorf("创建 Dubbo 接口引用 %s: %w", key.InterfaceName, pending.err)
	}
	close(pending.ready) // 先写好结果，再唤醒等待方。
	client.mu.Unlock()
	return pending.service, pending.err
}
