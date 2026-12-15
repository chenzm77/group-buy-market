package nacos

import (
	"context"
	"fmt"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
	"log/slog"
	"net"
	"slices"
	"strconv"
	"sync"
	"time"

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
	retired       map[string]time.Time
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
		subscriptions: make(map[string]*vo.SubscribeParam), retired: make(map[string]time.Time), snapshots: make(map[string]*instanceSnapshot),
	}
}

// 同一服务的所有接口、所有版本共用一次订阅。
func (discovery *HTTPDiscovery) Prepare(serviceName string) error {
	discovery.prepareMu.Lock()
	defer discovery.prepareMu.Unlock()
	if _, ok := discovery.subscriptions[serviceName]; ok {
		return nil
	}
	snapshot := &instanceSnapshot{}
	subscription := &vo.SubscribeParam{
		ServiceName: serviceName, GroupName: discovery.group,
		SubscribeCallback: func(instances []model.Instance, err error) {
			discovery.mu.Lock()
			defer discovery.mu.Unlock()
			*snapshot = instanceSnapshot{byVersion: endpointsByVersion(instances), err: err}
		},
	}
	if err := discovery.sdk.Subscribe(subscription); err != nil {
		_ = discovery.sdk.Unsubscribe(subscription)
		return err
	}
	instances, err := discovery.sdk.SelectAllInstances(vo.SelectAllInstancesParam{ServiceName: serviceName, GroupName: discovery.group})
	if err != nil {
		_ = discovery.sdk.Unsubscribe(subscription)
		return err
	}
	discovery.mu.Lock()
	// 初始化期间可能先收到推送，保留推送的较新结果。空实例列表也是有效快照。
	if snapshot.byVersion == nil {
		snapshot.byVersion = endpointsByVersion(instances)
	}
	discovery.snapshots[serviceName] = snapshot
	discovery.mu.Unlock()
	discovery.subscriptions[serviceName] = subscription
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

func (discovery *HTTPDiscovery) Resolve(ctx context.Context, serviceName, version string) ([]string, error) {
	if err := ctx.Err(); err != nil {
		return nil, err
	}
	discovery.mu.RLock()
	defer discovery.mu.RUnlock()
	snapshot := discovery.snapshots[serviceName]
	if snapshot == nil {
		return nil, fmt.Errorf("HTTP 服务 %s 尚未订阅", serviceName)
	}
	if snapshot.err != nil {
		return nil, snapshot.err
	}
	return slices.Clone(snapshot.byVersion[version]), nil
}

func (discovery *HTTPDiscovery) Close() {
	discovery.prepareMu.Lock()
	defer discovery.prepareMu.Unlock()
	for _, subscription := range discovery.subscriptions {
		_ = discovery.sdk.Unsubscribe(subscription)
	}
	if discovery.closeClient != nil {
		discovery.closeClient()
	}
}

// HTTP 按服务名订阅，同一个服务只要还有一个 HTTP 版本在用就不能取消。
func (discovery *HTTPDiscovery) Reconcile(active []route.Manifest, now time.Time) {
	keep := make(map[string]bool)
	for _, manifest := range active {
		for _, endpoint := range manifest.Routes {
			if endpoint.Backend.HTTP != nil {
				keep[manifest.ServiceName] = true
				break
			}
		}
	}
	discovery.prepareMu.Lock()
	defer discovery.prepareMu.Unlock()
	for name, subscription := range discovery.subscriptions {
		if keep[name] {
			delete(discovery.retired, name)
			continue
		}
		since, found := discovery.retired[name]
		if !found {
			discovery.retired[name] = now
			continue
		}
		if now.Sub(since) < 5*time.Minute {
			continue
		}
		if err := discovery.sdk.Unsubscribe(subscription); err != nil {
			slog.Warn("取消 HTTP 服务订阅失败", "service", name, "error", err)
			continue
		}
		delete(discovery.retired, name)
		delete(discovery.subscriptions, name)
		discovery.mu.Lock()
		delete(discovery.snapshots, name)
		discovery.mu.Unlock()
	}
}
