package route

import (
	"fmt"
	"net/http"
	"reflect"
	"slices"
	"sync"
	"sync/atomic"
)

// snapshot 在一次刷新后整体发布。已匹配的请求继续使用原快照的规则和执行计划。
type snapshot struct {
	registered int
	// 已见契约保留到目录退役，停流期间也不能篡改同一版本。
	manifests map[string]Manifest
	compiled  map[TrafficTarget]*compiledTarget
	entries   map[Key]*targetSelection
	patterns  patternIndex
}

type targetSelection struct {
	defaultTarget *compiledTarget
	canaryTarget  *compiledTarget
	canary        *RouteCanary
	bucketKey     string
}

// 每个目标对应一份版本清单，Dubbo 和 HTTP 各自的执行计划已在刷新时装配。
type compiledTarget struct {
	policies map[Key]GatewayPolicy
	identity TrafficTarget
	routes   map[Key]ResolvedRoute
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

type Router struct {
	compiler Compiler
	updateMu sync.Mutex
	current  atomic.Pointer[snapshot]
}

func NewRouter() *Router {
	router := &Router{}
	router.current.Store(&snapshot{})
	return router
}

// VersionSelector 固定本次匹配的规则，在取得可信身份后选择目标及其完整契约。
type VersionSelector interface {
	NeedsIdentity() bool
	Select(userID int64) (ResolvedRoute, bool)
}

type entrySelector struct {
	key       Key
	selection *targetSelection
}

// SetCompiler 必须在启动同步器前调用。
func (router *Router) SetCompiler(compiler Compiler) {
	router.compiler = compiler
}

func (router *Router) Match(method, path string) (VersionSelector, bool) {
	return router.MatchHost("", method, path)
}

func (selector entrySelector) NeedsIdentity() bool {
	return selector.selection.canary.needsIdentity()
}

func (selector entrySelector) Select(userID int64) (ResolvedRoute, bool) {
	resolved, found := selector.lookup(userID)
	resolved.Route = CloneRoute(resolved.Route)
	return resolved, found
}

// Dispatch 只携带入口鉴权和执行所需的字段，不向调用方暴露快照里的可变配置。
type Dispatch struct {
	ServiceName    string
	ServiceVersion string
	Access         Access
	ExecutionPlan  http.Handler
}

func SelectForDispatch(selector VersionSelector, userID int64) (Dispatch, bool) {
	return selectDispatch(selector, userID, nil)
}
func selectDispatch(selector VersionSelector, userID int64, request *http.Request) (Dispatch, bool) {
	var resolved ResolvedRoute
	var found bool
	if entry, ok := selector.(entrySelector); ok {
		resolved, found = entry.lookupRequest(userID, request)
	} else {
		resolved, found = selector.Select(userID)
	}
	return Dispatch{resolved.ServiceName, resolved.ServiceVersion, resolved.Route.Access, resolved.ExecutionPlan}, found
}

func (selector entrySelector) lookup(userID int64) (ResolvedRoute, bool) {
	return selector.lookupRequest(userID, nil)
}
func (selector entrySelector) lookupRequest(userID int64, request *http.Request) (ResolvedRoute, bool) {
	target := selector.selection.defaultTarget
	if selector.selection.canary.matchesRequest(selector.selection.bucketKey, userID, request) {
		target = selector.selection.canaryTarget
	}
	resolved, found := target.routes[selector.key]
	if !found {
		return ResolvedRoute{ServiceName: target.identity.ServiceName, ServiceVersion: target.identity.ServiceVersion}, false
	}
	return resolved, true
}

// replace 只编译 traffic 引用的已登记契约，再按 traffic 生成对外入口。全部成功才发布快照。
func (router *Router) replace(catalog Catalog, manifests map[string]Manifest, traffic Traffic) error {
	router.updateMu.Lock()
	defer router.updateMu.Unlock()
	previous := router.current.Load()
	next := &snapshot{registered: len(catalog.DataIDs), manifests: make(map[string]Manifest)}
	required := traffic.requiredManifests()
	policies, err := policiesByService(traffic.GatewayPolicies, manifests, required)
	if err != nil {
		return err
	}
	targets := make(map[TrafficTarget]*compiledTarget)
	for _, dataID := range catalog.DataIDs {
		if !required[dataID] {
			if old, ok := previous.manifests[dataID]; ok {
				next.manifests[dataID] = old
			}
			continue
		}
		manifest, found := manifests[dataID]
		if !found {
			return fmt.Errorf("缺少清单: %s", dataID)
		}
		if old, exists := previous.manifests[dataID]; exists {
			if !reflect.DeepEqual(manifest, old) {
				return fmt.Errorf("%s 同一服务版本的契约不可修改，请发布新 serviceVersion", dataID)
			}
			target := TrafficTarget{old.ServiceName, old.ServiceVersion}
			if compiled := previous.compiled[target]; compiled != nil && reflect.DeepEqual(compiled.policies, policies[manifest.ServiceName]) {
				next.manifests[dataID] = old
				targets[target] = compiled
				continue
			}
		}
		manifest = cloneManifest(manifest)
		next.manifests[dataID] = manifest
		compiled, err := router.compileManifest(manifest, policies[manifest.ServiceName])
		if err != nil {
			return fmt.Errorf("%s: %w", dataID, err)
		}
		targets[compiled.identity] = compiled
	}
	entries, err := buildEntryIndex(traffic, targets)
	if err != nil {
		return err
	}
	next.patterns, err = indexPatterns(entries)
	if err != nil {
		return err
	}
	next.compiled = targets
	next.entries = entries
	router.current.Store(next)
	return nil
}

func (router *Router) compileManifest(manifest Manifest, policies map[Key]GatewayPolicy) (*compiledTarget, error) {
	routes := make(map[Key]ResolvedRoute, len(manifest.Routes))
	for _, contract := range manifest.Routes {
		key := contract.Key()
		if p, ok := policies[key]; ok {
			updated, err := p.apply(contract)
			if err != nil {
				return nil, err
			}
			contract = updated
		}
		resolved := ResolvedRoute{ServiceName: manifest.ServiceName, ServiceVersion: manifest.ServiceVersion, Route: contract}
		if router.compiler != nil {
			compilerInput := resolved
			compilerInput.Route = CloneRoute(contract)
			plan, err := router.compiler(compilerInput)
			if err != nil {
				return nil, fmt.Errorf("装配 %s %s: %w", key.Method, key.Path, err)
			}
			resolved.ExecutionPlan = plan
		}
		routes[key] = resolved
	}
	return &compiledTarget{policies: policies, identity: TrafficTarget{manifest.ServiceName, manifest.ServiceVersion}, routes: routes}, nil
}

// 每个入口优先采用显式规则，其余入口继承唯一启用服务的策略。
func buildEntryIndex(traffic Traffic, targets map[TrafficTarget]*compiledTarget) (map[Key]*targetSelection, error) {
	entries := make(map[Key]*targetSelection)
	overrides := make(map[Key]bool, len(traffic.RouteOverrides))
	for _, override := range traffic.RouteOverrides {
		key := Key{override.Host, override.HTTPMethod, override.Path}
		selection, err := bindSelection(targets, override.DefaultTarget, override.Canary, key.bucketKey())
		if err != nil {
			return nil, fmt.Errorf("入口 %s %s: %w", key.Method, key.Path, err)
		}
		for _, target := range []*compiledTarget{selection.defaultTarget, selection.canaryTarget} {
			if target == nil {
				continue
			}
			if _, found := target.routes[key]; !found {
				return nil, fmt.Errorf("目标 %s@%s 缺少入口 %s %s", target.identity.ServiceName, target.identity.ServiceVersion, key.Method, key.Path)
			}
		}
		overrides[key] = true
		entries[key] = selection
	}
	for serviceName, policy := range traffic.Services {
		var canary *RouteCanary
		if rule := policy.Canary; rule != nil {
			canary = &RouteCanary{Target: TrafficTarget{serviceName, rule.Version}, UserIDs: rule.UserIDs, Percentage: rule.Percentage}
		}
		selection, err := bindSelection(targets, TrafficTarget{serviceName, policy.DefaultVersion}, canary, serviceName)
		if err != nil {
			return nil, err
		}
		for _, target := range []*compiledTarget{selection.defaultTarget, selection.canaryTarget} {
			if target == nil {
				continue
			}
			for key := range target.routes {
				if overrides[key] {
					continue
				}
				if existing := entries[key]; existing != nil && existing != selection {
					return nil, fmt.Errorf("入口 %s %s 同时由 %s 和 %s 启用，需要 routeOverrides 指定目标", key.Method, key.Path, existing.defaultTarget.identity.ServiceName, serviceName)
				}
				entries[key] = selection
			}
		}
	}
	return entries, nil
}

func bindSelection(targets map[TrafficTarget]*compiledTarget, defaultTarget TrafficTarget, canary *RouteCanary, bucketKey string) (*targetSelection, error) {
	selection := &targetSelection{defaultTarget: targets[defaultTarget], bucketKey: bucketKey}
	if selection.defaultTarget == nil {
		return nil, fmt.Errorf("默认目标 %s@%s 未登记或未加载", defaultTarget.ServiceName, defaultTarget.ServiceVersion)
	}
	if canary != nil {
		selection.canaryTarget = targets[canary.Target]
		if selection.canaryTarget == nil {
			return nil, fmt.Errorf("灰度目标 %s@%s 未登记或未加载", canary.Target.ServiceName, canary.Target.ServiceVersion)
		}
		selection.canary = cloneRouteCanary(canary)
	}
	return selection, nil
}

func cloneManifest(manifest Manifest) Manifest {
	manifest.Routes = slices.Clone(manifest.Routes)
	for index := range manifest.Routes {
		manifest.Routes[index] = CloneRoute(manifest.Routes[index])
	}
	return manifest
}

// Summary 分别报告已登记版本数、默认目标实际对外提供的入口数。
func (router *Router) Summary() (versions, routes int) {
	current := router.current.Load()
	for key, selection := range current.entries {
		if _, found := selection.defaultTarget.routes[key]; found {
			routes++
		}
	}
	return current.registered, routes
}
