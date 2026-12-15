// Package nacos 封装配置中心的读取、订阅以及 HTTP 服务的实例发现。
package nacos

import (
	"crypto/md5"
	"fmt"
	"net"
	"strconv"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"
	"github.com/nacos-group/nacos-sdk-go/v2/clients"
	"github.com/nacos-group/nacos-sdk-go/v2/clients/config_client"
	"github.com/nacos-group/nacos-sdk-go/v2/common/constant"
	"github.com/nacos-group/nacos-sdk-go/v2/vo"
)

// ConfigClient 保存官方 SDK 对象，以及本项目统一使用的配置 Group。
// 字段小写开头，只允许 nacos 包内部访问；外部通过下面的公开方法使用它。
type ConfigClient struct {
	sdk   config_client.IConfigClient
	group string
}

// NewConfigClient 是普通工厂函数，返回 *ConfigClient（对象指针）和 error；不是 Go 的特殊构造方法。
func NewConfigClient(settings config.Nacos) (*ConfigClient, error) {
	host, portText, err := net.SplitHostPort(settings.ServerAddr)
	if err != nil || host == "" {
		return nil, fmt.Errorf("Nacos server-addr 必须是 host:port")
	}
	port, err := strconv.ParseUint(portText, 10, 16)
	if err != nil || port == 0 {
		return nil, fmt.Errorf("Nacos server-addr 端口无效")
	}
	// 这里才真正创建官方 SDK 客户端。
	// Namespace 属于客户端配置；Group/DataId 在后面的每次读取、监听调用中传入。
	sdk, err := clients.NewConfigClient(vo.NacosClientParam{
		ClientConfig: &constant.ClientConfig{
			NamespaceId:        settings.Namespace,
			Username:           settings.Username,
			Password:           settings.Password,
			TimeoutMs:          3000,
			CacheDir:           settings.CacheDir,
			LogDir:             settings.LogDir,
			LogLevel:           "warn",
			DisableUseSnapShot: true, // 首次启动不把磁盘旧配置误认为当前发布内容。
		},
		ServerConfigs: []constant.ServerConfig{{IpAddr: host, Port: port, Scheme: "http", ContextPath: "/nacos"}},
	})
	if err != nil {
		return nil, fmt.Errorf("创建 Nacos 配置客户端: %w", err)
	}
	// &ConfigClient{...} 表示创建并取地址；调用方持有这个包装对象，不直接操作 SDK 字段。
	return &ConfigClient{sdk: sdk, group: settings.Group}, nil
}

// configClient 是 Get 的方法接收者，类似 Java 实例方法中的 this。
// 返回的是原始配置文本；该文本是 YAML 还是 JSON，由上层决定如何解析。
func (configClient *ConfigClient) Get(dataID string) (string, error) {
	return configClient.sdk.GetConfig(vo.ConfigParam{DataId: dataID, Group: configClient.group})
}

// onChange func() 表示“参数本身是一个无参、无返回值的函数”，可以类比 Runnable。
// 注册时不会一直堵在这里；后续由 SDK 在配置变化时调用这个函数。
func (configClient *ConfigClient) Listen(dataID string, onChange func()) error {
	return configClient.sdk.ListenConfig(vo.ConfigParam{
		DataId: dataID, Group: configClient.group,
		// SDK 原本提供 Namespace、Group、DataId、内容四个回调参数。
		// 用 _ 表示本层不使用它们：我们只通知变化，避免直接应用可能过时的回调内容。
		OnChange: func(_, _, _, _ string) {
			// 回调只通知有变化，读取最新值由路由同步器串行完成。
			onChange()
		},
	})
}

// CancelListen 只撤销指定配置的监听，不删除 Nacos 中的配置。
func (configClient *ConfigClient) CancelListen(dataID string) error {
	return configClient.sdk.CancelListenConfig(vo.ConfigParam{DataId: dataID, Group: configClient.group})
}

// Close 释放 SDK 连接和后台工作；由 main 在退出时调用。
func (configClient *ConfigClient) Close() {
	configClient.sdk.CloseClient()
}

// CompareAndPublish 使用 Nacos 规定的旧内容 MD5 做 CAS，禁止盲覆盖。
func (configClient *ConfigClient) CompareAndPublish(dataID, previous, candidate string) error {
	if previous == "" || candidate == "" {
		return fmt.Errorf("缺少现有配置或候选配置")
	}
	ok, err := configClient.sdk.PublishConfig(vo.ConfigParam{
		DataId: dataID, Group: configClient.group, Content: candidate, Type: "json",
		CasMd5: fmt.Sprintf("%x", md5.Sum([]byte(previous))),
	})
	if err != nil {
		return err
	}
	if !ok {
		return fmt.Errorf("Nacos 未接受更新，请重新读取并核对当前配置")
	}
	return nil
}
