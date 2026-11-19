package nacos

import (
	"context"
	"fmt"
	"net"
	"slices"
	"strconv"
	"sync"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"
	"github.com/nacos-group/nacos-sdk-go/v2/clients"
	"github.com/nacos-group/nacos-sdk-go/v2/common/constant"
	"github.com/nacos-group/nacos-sdk-go/v2/model"
	"github.com/nacos-group/nacos-sdk-go/v2/vo"
)

type instanceSource interface {
	Subscribe(*vo.SubscribeParam) error
	Unsubscribe(*vo.SubscribeParam) error
	SelectAllInstances(vo.SelectAllInstancesParam) ([]model.Instance, error)
}
type instanceSnapshot struct {
	byVersion map[string][]string
	err       error
}

// HTTPDiscovery 在配置装配时订阅，业务请求只读取本地实例快照。
type HTTPDiscovery struct {
	sdk           instanceSource
	group         string
	closeClient   func()
	prepareMu     sync.Mutex
	mu            sync.RWMutex
	subscriptions map[string]*vo.SubscribeParam
	snapshots     map[string]*instanceSnapshot
}

func NewHTTPDiscovery(settings config.Nacos) (*HTTPDiscovery, error) {
	host, portText, err := net.SplitHostPort(settings.ServerAddr)
	if err != nil {
		return nil, err
	}
	port, err := strconv.ParseUint(portText, 10, 16)
	if err != nil {
		return nil, err
	}
	sdk, err := clients.NewNamingClient(vo.NacosClientParam{
		ClientConfig: &constant.ClientConfig{
			NamespaceId:          settings.Namespace,
			Username:             settings.Username,
			Password:             settings.Password,
			TimeoutMs:            3000,
			CacheDir:             settings.CacheDir + "/http-discovery",
			LogDir:               settings.LogDir,
			LogLevel:             "warn",
			NotLoadCacheAtStart:  true,
			UpdateCacheWhenEmpty: true, // 最后一个节点下线也更新快照。
		},
		ServerConfigs: []constant.ServerConfig{{IpAddr: host, Port: port, Scheme: "http", ContextPath: "/nacos"}},
	})
	if err != nil {
		return nil, err
	}
	return newHTTPDiscovery(sdk, settings.HTTPRegistryGroup, sdk.CloseClient), nil
}

func newHTTPDiscovery(sdk instanceSource, group string, closeClient func()) *HTTPDiscovery {
	return &HTTPDiscovery{
		sdk: sdk, group: group, closeClient: closeClient,
		subscriptions: make(map[string]*vo.SubscribeParam), snapshots: make(map[string]*instanceSnapshot),
	}
}

// 同一服务的所有接口、所有版本共用一次订阅。
func (d *HTTPDiscovery) Prepare(serviceName string) error {
	d.prepareMu.Lock()
	defer d.prepareMu.Unlock()
	if _, ok := d.subscriptions[serviceName]; ok {
		return nil
	}
	snapshot := &instanceSnapshot{}
	subscription := &vo.SubscribeParam{
		ServiceName: serviceName, GroupName: d.group,
		SubscribeCallback: func(instances []model.Instance, err error) {
			d.mu.Lock()
			defer d.mu.Unlock()
			*snapshot = instanceSnapshot{byVersion: endpointsByVersion(instances), err: err}
		},
	}
	if err := d.sdk.Subscribe(subscription); err != nil {
		_ = d.sdk.Unsubscribe(subscription)
		return err
	}
	instances, err := d.sdk.SelectAllInstances(vo.SelectAllInstancesParam{ServiceName: serviceName, GroupName: d.group})
	if err != nil {
		_ = d.sdk.Unsubscribe(subscription)
		return err
	}
	d.mu.Lock()
	// 初始化期间可能先收到推送，保留推送的较新结果。空实例列表也是有效快照。
	if snapshot.byVersion == nil {
		snapshot.byVersion = endpointsByVersion(instances)
	}
	d.snapshots[serviceName] = snapshot
	d.mu.Unlock()
	d.subscriptions[serviceName] = subscription
	return nil
}

func endpointsByVersion(instances []model.Instance) map[string][]string {
	byVersion := make(map[string][]string)
	for _, instance := range instances {
		version := instance.Metadata["serviceVersion"]
		if version == "" || !instance.Healthy || !instance.Enable || !(instance.Weight > 0) ||
			instance.Ip == "" || instance.Port == 0 || instance.Port > 65535 {
			continue
		}
		scheme := instance.Metadata["scheme"]
		switch scheme {
		case "":
			scheme = "http"
		case "http", "https":
		default:
			continue
		}
		address := net.JoinHostPort(instance.Ip, strconv.FormatUint(instance.Port, 10))
		byVersion[version] = append(byVersion[version], scheme+"://"+address)
	}
	return byVersion
}

func (d *HTTPDiscovery) Resolve(ctx context.Context, serviceName, version string) ([]string, error) {
	if err := ctx.Err(); err != nil {
		return nil, err
	}
	d.mu.RLock()
	defer d.mu.RUnlock()
	snapshot := d.snapshots[serviceName]
	if snapshot == nil {
		return nil, fmt.Errorf("HTTP 服务 %s 尚未订阅", serviceName)
	}
	if snapshot.err != nil {
		return nil, snapshot.err
	}
	return slices.Clone(snapshot.byVersion[version]), nil
}

func (d *HTTPDiscovery) Close() {
	d.prepareMu.Lock()
	defer d.prepareMu.Unlock()
	for _, s := range d.subscriptions {
		_ = d.sdk.Unsubscribe(s)
	}
	if d.closeClient != nil {
		d.closeClient()
	}
}
