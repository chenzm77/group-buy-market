package route

import (
	"fmt"
	"reflect"
	"slices"
	"sync"
	"sync/atomic"
)

// snapshot 同时保存发现结果、路径归属和流量规则。发布后所有 Map 都只读。
// 每次请求只取一次指针，避免一次调用混用新旧配置。
type snapshot struct {
	manifests map[string]Manifest      // DataId -> 完整契约，用于检测同版本内容被修改
	owners    map[Key]string           // HTTP 方法 + 路径 -> 服务名，合并该服务所有版本的路径
	services  map[string]serviceRoutes // 服务名 -> 默认/灰度规则和各版本独立的路由表
}

type serviceRoutes struct {
	defaultVersion string
	canary         *Canary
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

// Match 是一次请求匹配到的服务及其版本选择能力。它固定同一份快照，
// 在身份查询期间发生热更新，也不会把新规则和旧路由混用。
// 通过只读方法提供能力，不把内部 Map 暴露给 HTTP 层。
type Match interface {
	NeedsIdentity() bool
	Select(userID int64) (Entry, bool)
}

type serviceMatch struct {
	serviceName string
	key         Key
	service     serviceRoutes
}

// Match 根据方法和路径定位服务；没有配置默认版本的服务尚未启用。
func (s *Store) Match(method, path string) (Match, bool) {
	current := s.current.Load()
	key := Key{Method: method, Path: path}
	serviceName, found := current.owners[key]
	service := current.services[serviceName]
	if !found || service.defaultVersion == "" {
		return nil, false
	}
	return serviceMatch{serviceName: serviceName, key: key, service: service}, true
}

func (m serviceMatch) NeedsIdentity() bool {
	return m.service.canary.needsIdentity()
}

// Select 先决定版本，再查该版完整路由；缺少接口直接返回未命中。
// userID=0 表示匿名。身份由调用方从可信 Session 获得。
func (m serviceMatch) Select(userID int64) (Entry, bool) {
	version := m.service.defaultVersion
	if m.service.canary.matches(m.serviceName, userID) {
		version = m.service.canary.Version
	}
	versionRoutes := m.service.versions[version]
	selectedRoute, found := versionRoutes[m.key]
	selectedRoute.ParameterTypes = slices.Clone(selectedRoute.ParameterTypes)
	return Entry{ServiceName: m.serviceName, ServiceVersion: version, Route: selectedRoute}, found
}

// replace 只接收已解析的数据；构建与跨文件校验全部完成后一次性生效。
// catalog 移除仍被默认或灰度配置引用的版本会失败，应先移除对应引用。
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
		if selection.Canary != nil {
			if _, found := service.versions[selection.Canary.Version]; !found {
				return fmt.Errorf("服务 %s 的灰度版本 %s 未登记或未加载", serviceName, selection.Canary.Version)
			}
		}
		service.defaultVersion = selection.DefaultVersion
		service.canary = cloneCanary(selection.Canary)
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
