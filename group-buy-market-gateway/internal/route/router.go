package route

import (
	"fmt"
	"net/http"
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
	canary         *CanaryRule
	handlers       map[string]map[Key]http.Handler
	versions       map[string]map[Key]Route
}

// Router 持有当前路由快照，为请求匹配服务并提供版本选择入口。
// Synchronizer 更新快照，HTTP 处理器查询路由；读请求不获取更新锁。
type Compiler func(ResolvedRoute) (http.Handler, error)

type Router struct {
	compiler Compiler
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

func NewRouter() *Router {
	router := &Router{}
	router.current.Store(emptySnapshot())
	return router
}

// VersionSelector 根据用户身份选择服务版本，再返回该版本的完整路由。
// 它在匹配到服务时固定同一份快照，
// 在身份查询期间发生热更新，也不会把新规则和旧路由混用。
// 通过只读方法提供能力，不把内部 Map 暴露给 HTTP 层。
type VersionSelector interface {
	NeedsIdentity() bool
	Select(userID int64) (ResolvedRoute, bool)
}

type serviceVersionSelector struct {
	serviceName string
	key         Key
	service     serviceRoutes
}

// SetCompiler 必须在启动同步器前调用；配置不兼容时整份快照不生效。
func (r *Router) SetCompiler(compiler Compiler) {
	r.compiler = compiler
}

// Match 根据方法和路径定位服务；没有配置默认版本的服务尚未启用。
func (r *Router) Match(method, path string) (VersionSelector, bool) {
	current := r.current.Load()
	key := Key{Method: method, Path: path}
	serviceName, found := current.owners[key]
	service := current.services[serviceName]
	if !found || service.defaultVersion == "" {
		return nil, false
	}
	return serviceVersionSelector{serviceName: serviceName, key: key, service: service}, true
}

func (m serviceVersionSelector) NeedsIdentity() bool {
	return m.service.canary.needsIdentity()
}

// Select 先决定版本，再查该版完整路由；缺少接口直接返回未命中。
// userID=0 表示匿名。身份由调用方从可信 Session 获得。
func (m serviceVersionSelector) Select(userID int64) (ResolvedRoute, bool) {
	version := m.service.defaultVersion
	if m.service.canary.matches(m.serviceName, userID) {
		version = m.service.canary.Version
	}
	versionRoutes := m.service.versions[version]
	selectedRoute, found := versionRoutes[m.key]
	selectedRoute = CloneRoute(selectedRoute)
	return ResolvedRoute{ServiceName: m.serviceName, ServiceVersion: version, Route: selectedRoute, Handler: m.service.handlers[version][m.key]}, found
}

// replace 只接收已解析的数据；构建与跨文件校验全部完成后一次性生效。
// catalog 移除仍被默认或灰度配置引用的版本会失败，应先移除对应引用。
func (r *Router) replace(catalog Catalog, incoming map[string]Manifest, traffic Traffic) error {
	r.updateMu.Lock()
	defer r.updateMu.Unlock()
	previous := r.current.Load()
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
			service.handlers = make(map[string]map[Key]http.Handler)
		}
		routes := make(map[Key]Route)
		handlers := make(map[Key]http.Handler)
		for _, route := range manifest.Routes {
			key := Key{Method: route.HTTPMethod, Path: route.Path}
			if owner, exists := next.owners[key]; exists && owner != manifest.ServiceName {
				return fmt.Errorf("路由 %s %s 同时属于 %s 和 %s", key.Method, key.Path, owner, manifest.ServiceName)
			}
			next.owners[key] = manifest.ServiceName
			routes[key] = route
			if r.compiler != nil {
				prepared, err := r.compiler(ResolvedRoute{ServiceName: manifest.ServiceName, ServiceVersion: manifest.ServiceVersion, Route: CloneRoute(route)})
				if err != nil {
					return fmt.Errorf("装配 %s %s: %w", key.Method, key.Path, err)
				}
				handlers[key] = prepared
			}
		}
		service.versions[manifest.ServiceVersion] = routes
		service.handlers[manifest.ServiceVersion] = handlers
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
		service.canary = cloneCanaryRule(selection.Canary)
		next.services[serviceName] = service
	}
	// 唯一生效点，之前任何失败都不影响当前服务中的快照。
	r.current.Store(next)
	return nil
}

func cloneManifest(manifest Manifest) Manifest {
	manifest.Routes = slices.Clone(manifest.Routes)
	for index := range manifest.Routes {
		manifest.Routes[index] = CloneRoute(manifest.Routes[index])
	}
	return manifest
}

// Summary 分别报告已加载版本数、默认版本实际对外提供的路由数。
func (r *Router) Summary() (versions, routes int) {
	current := r.current.Load()
	for _, service := range current.services {
		routes += len(service.versions[service.defaultVersion])
	}
	return len(current.manifests), routes
}
