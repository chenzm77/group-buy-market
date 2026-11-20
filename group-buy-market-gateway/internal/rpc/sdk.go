package rpc

import (
	"context"
	"fmt"
	"path/filepath"
	"time"

	"dubbo.apache.org/dubbo-go/v3/client"
	"dubbo.apache.org/dubbo-go/v3/common/constant"
	"dubbo.apache.org/dubbo-go/v3/filter/generic"
	"dubbo.apache.org/dubbo-go/v3/global"
	"dubbo.apache.org/dubbo-go/v3/graceful_shutdown"
	"dubbo.apache.org/dubbo-go/v3/registry"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"

	// Go 的 SPI 通过包初始化注册。这里只引入当前用到的协议、发现和调用插件。
	_ "dubbo.apache.org/dubbo-go/v3/cluster/cluster/failfast"
	_ "dubbo.apache.org/dubbo-go/v3/cluster/loadbalance/random"
	_ "dubbo.apache.org/dubbo-go/v3/filter/graceful_shutdown"
	_ "dubbo.apache.org/dubbo-go/v3/metadata/mapping/metadata"
	_ "dubbo.apache.org/dubbo-go/v3/metadata/report/nacos"
	_ "dubbo.apache.org/dubbo-go/v3/protocol/dubbo"
	_ "dubbo.apache.org/dubbo-go/v3/proxy/proxy_factory"
	_ "dubbo.apache.org/dubbo-go/v3/registry/directory"
	_ "dubbo.apache.org/dubbo-go/v3/registry/nacos"
	_ "dubbo.apache.org/dubbo-go/v3/registry/protocol"
	_ "dubbo.apache.org/dubbo-go/v3/registry/servicediscovery"
)

// New 创建一个共享 SDK 客户端；每个远程接口的引用在首次调用时创建并缓存。
// Nacos 配置读取仍归 internal/nacos；这里的 Nacos 连接用于 Dubbo 服务发现和元数据读取。
func New(settings config.Dubbo, nacos config.Nacos) (*Client, error) {
	sdk, err := client.NewClient(
		client.SetClientApplication(&global.ApplicationConfig{Name: settings.ApplicationName, MetadataType: "remote"}),
		client.WithClientNoCheck(),
		client.WithClientProtocolDubbo(),
		client.WithClientSerialization(constant.Hessian2Serialization),
		client.WithClientClusterFailFast(), // 不自动重试，避免以后开放写接口时重复执行。
		client.WithClientRetries(0),
		client.WithClientLoadBalanceRandom(),
		client.WithClientRequestTimeout(settings.Timeout),
		client.WithClientRegistry(registryOptions(settings, nacos)...),
		client.WithClientShutdown(
			graceful_shutdown.WithoutInternalSignal(),
			// 网关仅是 RPC consumer，HTTP 请求已经排空，不需要 provider 的下线等待窗口。
			graceful_shutdown.WithConsumerUpdateWaitTime(0),
			graceful_shutdown.WithOfflineRequestWindowTimeout(0),
		),
	)
	if err != nil {
		return nil, fmt.Errorf("创建 Dubbo 客户端: %w", err)
	}
	return newClient(settings.Timeout, func(key referenceKey) (*generic.GenericService, error) {
		return createSDKReference(sdk, key)
	}), nil
}

func registryOptions(settings config.Dubbo, nacos config.Nacos) []registry.Option {
	return []registry.Option{
		registry.WithID("nacos"), registry.WithNacos(),
		registry.WithAddress(nacos.ServerAddr), registry.WithNamespace(nacos.Namespace),
		registry.WithGroup(settings.RegistryGroup),
		registry.WithUsername(nacos.Username), registry.WithPassword(nacos.Password),
		registry.WithTimeout(3 * time.Second),
		registry.WithRegisterService(),      // 对齐 Java 的 register-mode: instance。
		registry.WithoutUseAsConfigCenter(), // 普通配置已经由我们自己的 config 包加载。
		registry.WithParams(map[string]string{
			constant.NacosCacheDirKey: filepath.Join(nacos.CacheDir, "rpc"),
			constant.NacosLogDirKey:   filepath.Join(nacos.LogDir, "rpc"),
			constant.NacosLogLevelKey: "warn",
		}),
	}
}

func createSDKReference(sdk *client.Client, key referenceKey) (service *generic.GenericService, err error) {
	// 当前 SDK 在引用初始化的一些失败分支会 panic。只在这个 SDK 边界转回 error，
	// 避免首次请求初始化失败把缓存永远留在“创建中”；HTTP 层不会把内部错误原文返回公网。
	defer func() {
		if failure := recover(); failure != nil {
			err = fmt.Errorf("Dubbo SDK 初始化引用失败: %v", failure)
		}
	}()
	return sdk.NewGenericService(key.InterfaceName,
		client.WithGroup(key.Group), client.WithVersion(key.Version),
		client.WithProvidedBy(key.ServiceName), // Manifest 已告诉我们接口属于哪个应用。
	)
}

// Close 在 HTTP 停止并处理完在途请求后调用。SDK 的关闭是进程级操作，网关只创建一个 Client。
func (client *Client) Close(ctx context.Context) error {
	return graceful_shutdown.Shutdown(ctx)
}
