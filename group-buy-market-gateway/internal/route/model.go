// Package route 对应 common.gateway 的 JSON 契约，并维护网关的只读路由索引。
package route

import (
	"cmp"
	"encoding/json"
	"fmt"
	"regexp"
	"slices"
	"strings"
)

// Access 是底层类型为 string 的新类型；这些常量用于表达现有权限约定。
// Go 不会因此自动禁止其他字符串，所以解析时仍要校验。这里只保存要求，不执行鉴权。
type Access string

const (
	Public        Access = "PUBLIC"
	OptionalLogin Access = "OPTIONAL_LOGIN"
	Login         Access = "LOGIN"
	Admin         Access = "ADMIN"
)

// Catalog 对应总目录 JSON：列出要读取的各服务版本 Manifest 的 DataId。
// json 标签把 Go 字段名映射到 Java 发布的 JSON 字段名；不是重新定义一套契约。
type Catalog struct {
	SchemaVersion int      `json:"schemaVersion"`
	DataIDs       []string `json:"dataIds"`
}

// Manifest 对应一个服务版本的完整契约；同一版本发布后不再修改。
// SchemaVersion 是 JSON 格式版本；ServiceVersion 同时标识契约和目标 Dubbo 服务版本。
type Manifest struct {
	SchemaVersion  int     `json:"schemaVersion"`
	ServiceName    string  `json:"serviceName"`
	ServiceVersion string  `json:"serviceVersion"`
	Routes         []Route `json:"routes"`
}

// Route 就是一条方法信息的容器，可类比 Java GatewayRoute。
// Path/HTTPMethod 用于查表，Access 用于后续鉴权，剩余字段用于后续 Dubbo 泛化调用。
// ParameterTypes 保存 Java 全类名字符串；Go 网关无需因此定义对应的业务 DTO 结构体。
type Route struct {
	Path           string   `json:"path"`
	HTTPMethod     string   `json:"httpMethod"`
	Access         Access   `json:"access"`
	InterfaceName  string   `json:"interfaceName"`
	DubboGroup     string   `json:"dubboGroup"`
	DubboVersion   string   `json:"dubboVersion"`
	MethodName     string   `json:"methodName"`
	ParameterTypes []string `json:"parameterTypes"`
}

// Key 是本机 Map 的键：同一路径的 GET 和 POST 是两条不同路由。
// 这个结构体的字段都是可比较的 string，因此整个结构体可以作为 Map 的 key。
type Key struct {
	Method string
	Path   string
}

// ResolvedRoute 是选版后的路由解析结果，包含服务名、服务版本和具体路由。
// 它是本机索引的模型，不要求 Java 在每条 Route 中重复发送 serviceName。
type ResolvedRoute struct {
	ServiceName    string
	ServiceVersion string
	Route          Route
}

var (
	serviceNamePattern    = regexp.MustCompile(`^[a-z][a-z0-9-]*$`)
	serviceVersionPattern = regexp.MustCompile(`^[0-9]+\.[0-9]+\.[0-9]+(?:-[0-9A-Za-z]+(?:[.-][0-9A-Za-z]+)*)?$`)
	pathPattern           = regexp.MustCompile(`^/api(?:/[A-Za-z0-9_-]+)+$`)
)

const manifestSeparator = "-gateway-api-"

func manifestDataID(serviceName, serviceVersion string) string {
	return serviceName + manifestSeparator + serviceVersion + ".json"
}

// 与 Java GatewayApiManifest 的版本和 DataId 长度约束保持一致。
func validServiceVersion(serviceName, serviceVersion string) bool {
	return serviceNamePattern.MatchString(serviceName) && len(serviceVersion) <= 64 &&
		serviceVersionPattern.MatchString(serviceVersion) && len(manifestDataID(serviceName, serviceVersion)) <= 255
}

func validManifestDataID(dataID string) bool {
	name, ok := strings.CutSuffix(dataID, ".json")
	separator := strings.LastIndex(name, manifestSeparator)
	return ok && separator > 0 && validServiceVersion(name[:separator], name[separator+len(manifestSeparator):])
}

// ParseCatalog：总目录 JSON -> Catalog，并检查格式和 DataId。
// 大写开头可被包外调用；下面 validate/validText 小写开头，只供 route 包内部使用。
func ParseCatalog(content string) (Catalog, error) {
	var catalog Catalog
	if _, err := decodeObject([]byte(content), &catalog, "schemaVersion", "dataIds"); err != nil {
		return Catalog{}, err
	}
	if catalog.SchemaVersion != 2 {
		return Catalog{}, fmt.Errorf("不支持的接口总目录 schemaVersion: %d", catalog.SchemaVersion)
	}
	seen := make(map[string]bool)
	for _, dataID := range catalog.DataIDs {
		if !validManifestDataID(dataID) || seen[dataID] {
			return Catalog{}, fmt.Errorf("接口总目录包含非法或重复的 DataId: %s", dataID)
		}
		seen[dataID] = true
	}
	slices.Sort(catalog.DataIDs)
	return catalog, nil
}

// ParseManifest：服务清单 JSON -> Manifest；单份清单内部的问题在这里拦住。
// 跨服务路由冲突、同版本内容是否变化，要到 Router 组装全表时才能判断。
func ParseManifest(dataID, content string) (Manifest, error) {
	var manifest Manifest
	fields, err := decodeObject([]byte(content), &manifest, "schemaVersion", "serviceName", "serviceVersion", "routes")
	if err != nil {
		return Manifest{}, err
	}
	// 文件名与内容中的服务名必须对应，不能把 User 清单放进 Auth 的 DataId。
	if manifest.SchemaVersion != 2 || !validServiceVersion(manifest.ServiceName, manifest.ServiceVersion) ||
		dataID != manifestDataID(manifest.ServiceName, manifest.ServiceVersion) {
		return Manifest{}, fmt.Errorf("清单的格式版本、服务名、DataId 或服务版本不合法: %s", dataID)
	}
	// group 可以为空；version 必须等于服务版本；parameterTypes 的 [] 表示零参数。
	// RawMessage 保留每条路由的原始 JSON，让我们还能区别“字段没传”和“字段传了空值”。
	// 仅看已经反序列化的 string 字段，这两种情况都可能变成 ""。
	var rawRoutes []json.RawMessage
	if err := json.Unmarshal(fields["routes"], &rawRoutes); err != nil {
		return Manifest{}, err
	}
	seen := make(map[Key]bool)
	for index := range manifest.Routes {
		// 取切片中该元素的地址，解码结果直接写进 manifest.Routes[index]。
		route := &manifest.Routes[index]
		if _, err := decodeObject(rawRoutes[index], route, "path", "httpMethod", "access", "interfaceName",
			"dubboGroup", "dubboVersion", "methodName", "parameterTypes"); err != nil {
			return Manifest{}, fmt.Errorf("第 %d 条路由: %w", index+1, err)
		}
		if err := route.validate(); err != nil {
			return Manifest{}, err
		}
		if route.DubboVersion != manifest.ServiceVersion {
			return Manifest{}, fmt.Errorf("路由 %s 的 dubboVersion 必须与 serviceVersion 相同", route.Path)
		}
		key := Key{Method: route.HTTPMethod, Path: route.Path}
		if seen[key] {
			return Manifest{}, fmt.Errorf("服务内路由重复: %s %s", key.Method, key.Path)
		}
		seen[key] = true
	}
	// 与 Java Manifest 的排序一致，避免同内容不同排列被误判成版本冲突。
	// func(a, b Route) int 是匿名比较函数，作用类似 Java Comparator。
	slices.SortFunc(manifest.Routes, func(a, b Route) int {
		if order := cmp.Compare(a.Path, b.Path); order != 0 {
			return order
		}
		return cmp.Compare(a.HTTPMethod, b.HTTPMethod)
	})
	return manifest, nil
}

// 这是 Route 的实例方法，r 是接收者；没有 *，所以这里接收的是结构体值的副本。
// 本方法只读取字段，不修改对象，检查失败通过 error 返回给调用方。
func (r Route) validate() error {
	if !pathPattern.MatchString(r.Path) {
		return fmt.Errorf("只支持 /api/ 开头的固定路径: %s", r.Path)
	}
	switch r.HTTPMethod {
	case "GET", "POST", "PUT", "PATCH", "DELETE":
	default:
		return fmt.Errorf("不支持的 HTTP 方法: %s", r.HTTPMethod)
	}
	switch r.Access {
	case Public, OptionalLogin, Login, Admin:
	default:
		return fmt.Errorf("未知权限不能默认放行: %s", r.Access)
	}
	if !validText(r.InterfaceName) || !validText(r.MethodName) || len(r.ParameterTypes) > 1 {
		return fmt.Errorf("RPC 接口名、方法名无效，或参数不是零参数/单 DTO: %s", r.Path)
	}
	if strings.Contains(r.DubboGroup, "${") || strings.Contains(r.DubboVersion, "${") {
		return fmt.Errorf("Dubbo group/version 不能包含未解析占位符: %s", r.Path)
	}
	for _, parameterType := range r.ParameterTypes {
		if !validText(parameterType) {
			return fmt.Errorf("参数类型不能为空或带首尾空格: %s", r.Path)
		}
	}
	return nil
}

func validText(value string) bool {
	return value != "" && strings.TrimSpace(value) == value
}
