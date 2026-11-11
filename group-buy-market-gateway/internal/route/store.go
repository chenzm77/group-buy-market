package route

import (
	"fmt"
	"reflect"
	"slices"
	"sync"
	"sync/atomic"
)

// snapshot 同时保存发现结果、路径归属和默认版本。发布后所有 Map 都只读。
// 每次请求只取一次指针，避免一次调用混用新旧配置。
type snapshot struct {
	manifests map[string]Manifest      // DataId -> 完整契约，用于检测同版本内容被修改
	owners    map[Key]string           // HTTP 方法 + 路径 -> 服务名，合并该服务所有版本的路径
	services  map[string]serviceRoutes // 服务名 -> 默认版本和各版本独立的路由表
}

type serviceRoutes struct {
	defaultVersion string
	versions       map[string]map[Key]Route
}

// Store 是 Watcher 和 HTTP 处理器共享的容器，读请求不获取更新锁。
type Store struct {
	updateMu sync.Mutex
	current  atomic.Pointer[snapshot]
}

func emptySnapshot() *snapshot {
	return &snapshot{
		manifests: make(map[string]Manifest),
		owners:    make(map[Key]string),
		services:  make(map[string]serviceRoutes),
	}
}

func NewStore() *Store {
	store := &Store{}
	store.current.Store(emptySnapshot())
	return store
}

// Lookup：确定所属服务 -> 选择默认版本 -> 查该版完整契约。
// 未配置默认版本表示尚未启用；该版缺接口也直接未命中，不借用其他版本。
func (s *Store) Lookup(method, path string) (Entry, bool) {
	current := s.current.Load()
	key := Key{Method: method, Path: path}
	serviceName := current.owners[key]
	service := current.services[serviceName]
	route, found := service.versions[service.defaultVersion][key]
	if !found {
		return Entry{}, false
	}
	// 切片需要单独复制，调用方不能通过返回值修改共享快照。
	route.ParameterTypes = slices.Clone(route.ParameterTypes)
	return Entry{ServiceName: serviceName, ServiceVersion: service.defaultVersion, Route: route}, true
}

// replace 只接收已解析的数据；构建与跨文件校验全部完成后一次性生效。
// catalog 移除仍被默认配置引用的版本会失败，应先切换或撤掉默认版本。
func (s *Store) replace(catalog Catalog, incoming map[string]Manifest, traffic Traffic) error {
	s.updateMu.Lock()
	defer s.updateMu.Unlock()
	previous := s.current.Load()
	next := emptySnapshot()
	for _, dataID := range catalog.DataIDs {
		manifest, found := incoming[dataID]
		if !found {
			return fmt.Errorf("缺少清单: %s", dataID)
		}
		if old, exists := previous.manifests[dataID]; exists && !reflect.DeepEqual(manifest, old) {
			return fmt.Errorf("%s 同一服务版本的契约不可修改，请发布新 serviceVersion", dataID)
		}
		manifest = cloneManifest(manifest)
		next.manifests[dataID] = manifest
		service, exists := next.services[manifest.ServiceName]
		if !exists {
			service.versions = make(map[string]map[Key]Route)
		}
		routes := make(map[Key]Route)
		for _, route := range manifest.Routes {
			key := Key{Method: route.HTTPMethod, Path: route.Path}
			if owner, exists := next.owners[key]; exists && owner != manifest.ServiceName {
				return fmt.Errorf("路由 %s %s 同时属于 %s 和 %s", key.Method, key.Path, owner, manifest.ServiceName)
			}
			next.owners[key] = manifest.ServiceName
			routes[key] = route
		}
		service.versions[manifest.ServiceVersion] = routes
		next.services[manifest.ServiceName] = service
	}
	for serviceName, selection := range traffic.Services {
		service := next.services[serviceName]
		if _, found := service.versions[selection.DefaultVersion]; !found {
			return fmt.Errorf("服务 %s 的默认版本 %s 未登记或未加载", serviceName, selection.DefaultVersion)
		}
		service.defaultVersion = selection.DefaultVersion
		next.services[serviceName] = service
	}
	// 唯一生效点，之前任何失败都不影响当前服务中的快照。
	s.current.Store(next)
	return nil
}

func cloneManifest(manifest Manifest) Manifest {
	manifest.Routes = slices.Clone(manifest.Routes)
	for index := range manifest.Routes {
		manifest.Routes[index].ParameterTypes = slices.Clone(manifest.Routes[index].ParameterTypes)
	}
	return manifest
}

// Summary 分别报告已加载版本数、默认版本实际对外提供的路由数。
func (s *Store) Summary() (versions, routes int) {
	current := s.current.Load()
	for _, service := range current.services {
		routes += len(service.versions[service.defaultVersion])
	}
	return len(current.manifests), routes
}
