package route

import (
	"fmt"
	"reflect"
	"slices"
	"sync"
	"sync/atomic"
)

// snapshot 是某一时刻的完整数据：原始服务快照用于比版本，扁平索引用于查请求。
// 创建期间可以写，发布以后不再修改。后续更新必须再造一个新的 snapshot。
type snapshot struct {
	manifests map[string]Manifest // DataId -> 服务完整快照
	routes    map[Key]Entry       // HTTP 方法 + 固定路径 -> 调用契约
}

// Store 是长期共享的容器；Watcher 和 HTTP 处理器持有同一个 *Store。
// HTTP 请求只读 current 指向的快照；更新流程构造新快照，再原子替换 current。
type Store struct {
	// 只串行化更新操作，不要求每个读请求获取这把锁。
	updateMu sync.Mutex
	// [snapshot] 是泛型类型参数，不是数组。可类比 AtomicReference<Snapshot>。
	// 原子性保护的是指针的切换，不能让 Map 的并发修改自动变安全；因此快照必须只读。
	current atomic.Pointer[snapshot]
}

// NewStore 先放入一张合法空表，后续 Lookup 即使在正式数据加载前也可以安全查找。
func NewStore() *Store {
	store := &Store{}
	store.current.Store(&snapshot{manifests: make(map[string]Manifest), routes: make(map[Key]Entry)})
	return store
}

// Lookup 只读取本机内存，不访问 Nacos。返回副本，调用方不能修改已发布路由表。
func (s *Store) Lookup(method, path string) (Entry, bool) {
	// Map 的双返回值：entry 是值，found 表示 key 是否存在，避免把零值误判成路由。
	// Load 一次取到当前快照；即便此刻另一处换了新表，这次仍能完整读取旧表。
	entry, found := s.current.Load().routes[Key{Method: method, Path: path}]
	// 结构体赋值会复制字段，但切片仍指向原底层数组；这里额外复制参数列表。
	// 否则调用方修改返回值中的 ParameterTypes，就能意外改到共享路由表。
	entry.Route.ParameterTypes = slices.Clone(entry.Route.ParameterTypes)
	return entry, found
}

// replace 接收已解析校验的完整目录和清单，构建成功后一次性发布。
// 总目录移除服务、服务清单移除接口，都会自然从新表中消失。
func (s *Store) replace(catalog Catalog, incoming map[string]Manifest) error {
	s.updateMu.Lock()
	// 无论正常结束还是中途 return error，都要解锁。
	defer s.updateMu.Unlock()
	previous := s.current.Load()
	// 不在旧表上删删改改。下面任意校验失败时，next 被丢弃，previous 完全不受影响。
	next := &snapshot{manifests: make(map[string]Manifest), routes: make(map[Key]Entry)}
	for _, dataID := range catalog.DataIDs {
		manifest, found := incoming[dataID]
		if !found {
			return fmt.Errorf("缺少清单: %s", dataID)
		}
		if old, exists := previous.manifests[dataID]; exists {
			// 不带表达式的 switch 类似 if/else if 链，逐个判断 case 的布尔条件。
			switch {
			case manifest.ReleaseRevision < old.ReleaseRevision:
				// 收到旧批次时，沿用该服务已有的新快照，不倒退。
				manifest = old
			case manifest.ReleaseRevision == old.ReleaseRevision && !reflect.DeepEqual(manifest, old):
				// Manifest 含切片，不能直接用 == 比整体内容；DeepEqual 做深层内容比较。
				return fmt.Errorf("%s 同一发布批次内容不同，必须增加 releaseRevision", dataID)
			}
		}
		next.manifests[dataID] = cloneManifest(manifest)
		for _, route := range next.manifests[dataID].Routes {
			key := Key{Method: route.HTTPMethod, Path: route.Path}
			if owner, exists := next.routes[key]; exists {
				return fmt.Errorf("路由 %s %s 同时属于 %s 和 %s", key.Method, key.Path, owner.ServiceName, manifest.ServiceName)
			}
			next.routes[key] = Entry{ServiceName: manifest.ServiceName, Route: route}
		}
	}
	// 唯一的生效点：请求看到的要么是完整旧表，要么是完整新表，不会看到半成品。
	s.current.Store(next)
	return nil
}

// 把两层切片都复制，避免传入数据和已发布快照共享可修改的底层数组。
// string 本身不可变，其他标量字段已经随结构体值复制，不需要再逐个复制。
func cloneManifest(manifest Manifest) Manifest {
	manifest.Routes = slices.Clone(manifest.Routes)
	for index := range manifest.Routes {
		manifest.Routes[index].ParameterTypes = slices.Clone(manifest.Routes[index].ParameterTypes)
	}
	return manifest
}

// Summary 区分初始化占位和“已发布但没有对外接口”的正版本空清单。
// 括号中的返回值带名字，方便表达含义；pendingServices 初始为 nil 切片，可直接 append。
func (s *Store) Summary() (routeCount int, pendingServices []string) {
	current := s.current.Load()
	for _, manifest := range current.manifests {
		if manifest.ReleaseRevision == 0 {
			pendingServices = append(pendingServices, manifest.ServiceName)
		}
	}
	slices.Sort(pendingServices)
	return len(current.routes), pendingServices
}
