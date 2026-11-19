// Package route 对应 common.gateway 的 JSON 契约，并维护网关的只读路由索引。
package route

import (
	"cmp"
	"encoding/json"
	"fmt"
	"net/http"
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
// SchemaVersion 是 JSON 格式版本；ServiceVersion 同时标识契约和目标服务版本。
type Manifest struct {
	SchemaVersion  int     `json:"schemaVersion"`
	ServiceName    string  `json:"serviceName"`
	ServiceVersion string  `json:"serviceVersion"`
	Routes         []Route `json:"routes"`
}

// Route 对应 Java GatewayRoute：公共入口、目标后端与处理声明分别表达。
type Route struct {
	Path       string   `json:"path"`
	HTTPMethod string   `json:"httpMethod"`
	Access     Access   `json:"access"`
	Backend    Backend  `json:"backend"`
	Behavior   Behavior `json:"behavior"`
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
	Handler        http.Handler `json:"-"`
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
	var raw struct {
		SchemaVersion  int               `json:"schemaVersion"`
		ServiceName    string            `json:"serviceName"`
		ServiceVersion string            `json:"serviceVersion"`
		Routes         []json.RawMessage `json:"routes"`
	}
	if _, err := decodeObject([]byte(content), &raw, "schemaVersion", "serviceName", "serviceVersion", "routes"); err != nil {
		return Manifest{}, err
	}
	if (raw.SchemaVersion != 2 && raw.SchemaVersion != 3) || !validServiceVersion(raw.ServiceName, raw.ServiceVersion) || dataID != manifestDataID(raw.ServiceName, raw.ServiceVersion) {
		return Manifest{}, fmt.Errorf("清单的格式版本、服务名、DataId 或服务版本不合法: %s", dataID)
	}
	manifest := Manifest{SchemaVersion: 3, ServiceName: raw.ServiceName, ServiceVersion: raw.ServiceVersion, Routes: make([]Route, 0, len(raw.Routes))}
	seen := make(map[Key]bool)
	for index, data := range raw.Routes {
		var r Route
		var err error
		if raw.SchemaVersion == 2 {
			r, err = decodeLegacyRoute(data)
		} else {
			_, err = decodeObject(data, &r, "path", "httpMethod", "access", "backend", "behavior")
		}
		if err != nil {
			return Manifest{}, fmt.Errorf("第 %d 条路由: %w", index+1, err)
		}
		if err := r.validate(); err != nil {
			return Manifest{}, err
		}
		if r.Backend.Dubbo != nil && r.Backend.Dubbo.DubboVersion != manifest.ServiceVersion {
			return Manifest{}, fmt.Errorf("路由 %s 的 dubboVersion 必须与 serviceVersion 相同", r.Path)
		}
		key := Key{r.HTTPMethod, r.Path}
		if seen[key] {
			return Manifest{}, fmt.Errorf("服务内路由重复: %s %s", key.Method, key.Path)
		}
		seen[key] = true
		manifest.Routes = append(manifest.Routes, r)
	}
	slices.SortFunc(manifest.Routes, func(a, b Route) int {
		if n := cmp.Compare(a.Path, b.Path); n != 0 {
			return n
		}
		return cmp.Compare(a.HTTPMethod, b.HTTPMethod)
	})
	return manifest, nil
}

func (r Route) validate() error {
	if !pathPattern.MatchString(r.Path) {
		return fmt.Errorf("只支持 /api/ 开头的固定路径: %s", r.Path)
	}
	switch r.HTTPMethod {
	case "GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS":
	default:
		return fmt.Errorf("不支持的 HTTP 方法: %s", r.HTTPMethod)
	}
	switch r.Access {
	case Public, OptionalLogin, Login, Admin:
	default:
		return fmt.Errorf("未知权限不能默认放行: %s", r.Access)
	}
	if err := r.Backend.validate(); err != nil {
		return err
	}
	if !validText(r.Behavior.RequestAdapter) || !validText(r.Behavior.ResponseAdapter) || !validText(r.Behavior.ErrorAdapter) {
		return fmt.Errorf("必须声明请求、响应和错误适配器")
	}
	return nil
}

func validText(value string) bool { return value != "" && strings.TrimSpace(value) == value }
