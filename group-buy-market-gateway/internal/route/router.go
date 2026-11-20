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
	manifests map[string]Manifest               // DataId -> 完整契约，用于检测同版本内容被修改
	owners    map[Key]string                    // HTTP 方法 + 路径 -> 服务名，合并该服务所有版本的路径
	services  map[string]versionedServiceRoutes // 服务名 -> 默认/灰度规则和各版本独立的路由表
}

type versionedServiceRoutes struct {
	defaultVersion          string
	canary                  *CanaryRule
	routesByVersion         map[string]map[Key]Route
	executionPlansByVersion map[string]map[Key]http.Handler
}

// Compiler 为指定服务版本的一条路由装配执行计划。
type Compiler func(ResolvedRoute) (http.Handler, error)

// ResolvedRoute 包含选中的服务版本、路由配置和已装配的执行计划。
type ResolvedRoute struct {
	ExecutionPlan  http.Handler `json:"-"`
	ServiceName    string
	ServiceVersion string
	Route          Route
}

// Router 持有当前路由快照，为请求匹配服务并提供版本选择入口。
// Synchronizer 更新快照，HTTP 处理器查询路由；读请求不获取更新锁。
type Router struct {
	compiler Compiler
	updateMu sync.Mutex
	current  atomic.Pointer[snapshot]
}

func emptySnapshot() *snapshot {
	return &snapshot{
		manifests: make(map[string]Manifest),
		owners:    make(map[Key]string),
		services:  make(map[string]versionedServiceRoutes),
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
	serviceName   string
	key           Key
	serviceRoutes versionedServiceRoutes
}

// SetCompiler 必须在启动同步器前调用；配置不兼容时整份快照不生效。
func (router *Router) SetCompiler(compiler Compiler) {
	router.compiler = compiler
}

// Match 根据方法和路径定位服务；没有配置默认版本的服务尚未启用。
func (router *Router) Match(method, path string) (VersionSelector, bool) {
	currentSnapshot := router.current.Load()
	key := Key{Method: method, Path: path}
	serviceName, found := currentSnapshot.owners[key]
	serviceRoutes := currentSnapshot.services[serviceName]
	if !found || serviceRoutes.defaultVersion == "" {
		return nil, false
	}
	return serviceVersionSelector{serviceName: serviceName, key: key, serviceRoutes: serviceRoutes}, true
}

func (selector serviceVersionSelector) NeedsIdentity() bool {
	return selector.serviceRoutes.canary.needsIdentity()
}

// Select 先决定版本，再查该版完整路由；缺少接口直接返回未命中。
// userID=0 表示匿名。身份由调用方从可信 Session 获得。
func (selector serviceVersionSelector) Select(userID int64) (ResolvedRoute, bool) {
	version := selector.serviceRoutes.defaultVersion
	if selector.serviceRoutes.canary.matches(selector.serviceName, userID) {
		version = selector.serviceRoutes.canary.Version
	}
	versionRoutes := selector.serviceRoutes.routesByVersion[version]
	selectedRoute, found := versionRoutes[selector.key]
	return ResolvedRoute{
		ServiceName:    selector.serviceName,
		ServiceVersion: version,
		Route:          CloneRoute(selectedRoute),
		ExecutionPlan:  selector.serviceRoutes.executionPlansByVersion[version][selector.key],
	}, found
}

// replace 只接收已解析的数据；构建与跨文件校验全部完成后一次性生效。
// catalog 移除仍被默认或灰度配置引用的版本会失败，应先移除对应引用。
func (router *Router) replace(catalog Catalog, manifests map[string]Manifest, traffic Traffic) error {
	router.updateMu.Lock()
	defer router.updateMu.Unlock()
	previousSnapshot := router.current.Load()
	nextSnapshot := emptySnapshot()
	for _, dataID := range catalog.DataIDs {
		manifest, found := manifests[dataID]
		if !found {
			return fmt.Errorf("缺少清单: %s", dataID)
		}
		if old, exists := previousSnapshot.manifests[dataID]; exists && !reflect.DeepEqual(manifest, old) {
			return fmt.Errorf("%s 同一服务版本的契约不可修改，请发布新 serviceVersion", dataID)
		}
		manifest = cloneManifest(manifest)
		nextSnapshot.manifests[dataID] = manifest
		serviceRoutes, exists := nextSnapshot.services[manifest.ServiceName]
		if !exists {
			serviceRoutes.routesByVersion = make(map[string]map[Key]Route)
			serviceRoutes.executionPlansByVersion = make(map[string]map[Key]http.Handler)
		}
		routes := make(map[Key]Route)
		executionPlans := make(map[Key]http.Handler)
		for _, route := range manifest.Routes {
			key := Key{Method: route.HTTPMethod, Path: route.Path}
			if owner, exists := nextSnapshot.owners[key]; exists && owner != manifest.ServiceName {
				return fmt.Errorf("路由 %s %s 同时属于 %s 和 %s", key.Method, key.Path, owner, manifest.ServiceName)
			}
			nextSnapshot.owners[key] = manifest.ServiceName
			routes[key] = route
			if router.compiler != nil {
				executionPlan, err := router.compiler(ResolvedRoute{ServiceName: manifest.ServiceName, ServiceVersion: manifest.ServiceVersion, Route: CloneRoute(route)})
				if err != nil {
					return fmt.Errorf("装配 %s %s: %w", key.Method, key.Path, err)
				}
				executionPlans[key] = executionPlan
			}
		}
		serviceRoutes.routesByVersion[manifest.ServiceVersion] = routes
		serviceRoutes.executionPlansByVersion[manifest.ServiceVersion] = executionPlans
		nextSnapshot.services[manifest.ServiceName] = serviceRoutes
	}
	for serviceName, selection := range traffic.Services {
		serviceRoutes := nextSnapshot.services[serviceName]
		if _, found := serviceRoutes.routesByVersion[selection.DefaultVersion]; !found {
			return fmt.Errorf("服务 %s 的默认版本 %s 未登记或未加载", serviceName, selection.DefaultVersion)
		}
		if selection.Canary != nil {
			if _, found := serviceRoutes.routesByVersion[selection.Canary.Version]; !found {
				return fmt.Errorf("服务 %s 的灰度版本 %s 未登记或未加载", serviceName, selection.Canary.Version)
			}
		}
		serviceRoutes.defaultVersion = selection.DefaultVersion
		serviceRoutes.canary = cloneCanaryRule(selection.Canary)
		nextSnapshot.services[serviceName] = serviceRoutes
	}
	// 唯一生效点，之前任何失败都不影响当前服务中的快照。
	router.current.Store(nextSnapshot)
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
func (router *Router) Summary() (versions, routes int) {
	currentSnapshot := router.current.Load()
	for _, serviceRoutes := range currentSnapshot.services {
		routes += len(serviceRoutes.routesByVersion[serviceRoutes.defaultVersion])
	}
	return len(currentSnapshot.manifests), routes
}
