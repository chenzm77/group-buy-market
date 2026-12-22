// Package config 负责启动引导和普通 YAML 配置装配，不负责组件热更新。
package config

import (
	"fmt"
	"net"
	"os"
	"strconv"
	"strings"
	"time"

	"gopkg.in/yaml.v3"
)

// Nacos 对应本地 YAML 的 nacos 节点，描述配置中心和 HTTP 注册中心的连接与分组。
// struct 是数据结构；大写开头的字段可被其他包访问，也能由 YAML 库填充。
// 字段后的反引号内容是标签：例如 ServerAddr 对应 YAML 键 server-addr。
type Nacos struct {
	ServerAddr        string `yaml:"server-addr"`
	Namespace         string `yaml:"namespace"`
	Group             string `yaml:"group"`
	HTTPRegistryGroup string `yaml:"http-registry-group"`
	Username          string `yaml:"username"`
	Password          string `yaml:"password"`
	CacheDir          string `yaml:"cache-dir"`
	LogDir            string `yaml:"log-dir"`
}

// Bootstrap 是第一阶段配置：Nacos 坐标 + 要读取的配置清单。
// []string 是字符串切片，可粗略类比 List<String>，不是固定长度数组。
type Bootstrap struct {
	Nacos         Nacos    `yaml:"nacos"`
	Imports       []string `yaml:"imports"`
	CatalogDataID string   `yaml:"gateway-catalog-data-id"`
	TrafficDataID string   `yaml:"gateway-traffic-data-id"`
}

// Redis 是装配好的连接参数，不是已经建立连接的 Redis 客户端。
type Redis struct {
	Host     string
	Port     int
	Password string
	Database int
}

// Authentication 由部署方选择，业务版本不能切换项目身份来源。
type Authentication struct {
	Provider string            `yaml:"provider"`
	APIKeys  map[string]string `yaml:"api-keys"`
}

type Config struct {
	HTTPUpstreams  map[string]map[string]string
	Authentication Authentication
	QuotaNamespace string
	ListenAddress  string
	CookieSecure   bool
	Redis          Redis
	Dubbo          Dubbo
}

// Dubbo 只保存网关作为 RPC 调用方需要的配置。
// 注册中心的地址、Namespace、账号复用 Bootstrap.Nacos；RegistryGroup 与配置 Group 分开表达。
type Dubbo struct {
	ApplicationName string
	RegistryGroup   string
	Timeout         time.Duration
}

// Source 只描述配置装配需要的读取能力，测试不需要真实 Nacos。
// Go 不写 implements：一个类型具有这个 Get 方法，就满足 Source 接口。
// 因此这里既能接收 *nacos.ConfigClient，也能接收测试中的内存配置源。
type Source interface {
	Get(dataID string) (string, error)
}

// LoadBootstrap：本地文件 -> 通用 Map -> Bootstrap 结构体 -> 必要信息检查。
func LoadBootstrap(path string) (Bootstrap, error) {
	data, err := os.ReadFile(path)
	if err != nil {
		return Bootstrap{}, fmt.Errorf("读取启动配置: %w", err)
	}
	document, err := parseYAML(string(data))
	if err != nil {
		return Bootstrap{}, fmt.Errorf("解析启动配置: %w", err)
	}
	// var 声明一个零值对象；&bootstrap 是取地址，让 bind 能填充这个对象。
	// Bootstrap{} 则是零值结构体字面量，失败时与 error 一起返回，调用方不应继续使用它。
	var bootstrap Bootstrap
	if err := bind(document, &bootstrap); err != nil {
		return Bootstrap{}, err
	}
	if bootstrap.Nacos.ServerAddr == "" || bootstrap.Nacos.Group == "" {
		return Bootstrap{}, fmt.Errorf("启动配置必须指定 Nacos 地址和 Group")
	}
	if bootstrap.Nacos.HTTPRegistryGroup == "" {
		bootstrap.Nacos.HTTPRegistryGroup = "GROUP_BUY_MARKET_HTTP"
	}
	if strings.TrimSpace(bootstrap.Nacos.HTTPRegistryGroup) != bootstrap.Nacos.HTTPRegistryGroup {
		return Bootstrap{}, fmt.Errorf("HTTP 注册分组不能包含首尾空格")
	}
	if strings.TrimSpace(bootstrap.CatalogDataID) != bootstrap.CatalogDataID || bootstrap.CatalogDataID == "" ||
		strings.TrimSpace(bootstrap.TrafficDataID) != bootstrap.TrafficDataID || bootstrap.TrafficDataID == "" ||
		bootstrap.CatalogDataID == bootstrap.TrafficDataID {
		return Bootstrap{}, fmt.Errorf("必须分别指定不同的接口总目录和流量配置 DataId，且不能包含首尾空格")
	}
	if len(bootstrap.Imports) == 0 {
		return Bootstrap{}, fmt.Errorf("启动配置必须指定 imports")
	}
	// make 创建可写 Map；这里用它当 Set。未出现的 key 读取出来是 bool 零值 false。
	seen := make(map[string]bool)
	// range 遍历切片时给出“下标、元素”；_ 表示这里不要下标，只需要 DataId。
	for _, dataID := range bootstrap.Imports {
		if strings.TrimSpace(dataID) != dataID || dataID == "" || seen[dataID] {
			return Bootstrap{}, fmt.Errorf("imports 中存在空白或重复的 DataId")
		}
		seen[dataID] = true
	}
	return bootstrap, nil
}

// Load 按 imports 顺序深度合并 YAML，最后解析环境变量并绑定 Go 配置。
// 这里只装配已需要的配置，不创建 Redis/Dubbo 客户端，也不监听普通配置变更。
func Load(source Source, imports []string) (Config, error) {
	// any 是 interface{} 的别名，能承载不同类型的值；这里 YAML 的形状尚未确定。
	// map[string]any 类似 Map<String, Object>，后面才会转换成明确的 Config。
	merged := make(map[string]any)
	for _, dataID := range imports {
		content, err := source.Get(dataID)
		if err != nil {
			return Config{}, fmt.Errorf("读取配置 %s: %w", dataID, err)
		}
		document, err := parseYAML(content)
		if err != nil {
			return Config{}, fmt.Errorf("解析配置 %s: %w", dataID, err)
		}
		merge(merged, document)
	}

	// 直接读取网关自己的配置节点，没有 Java 配置兼容分支。
	// 数字先接为字符串，同时兼容 YAML 数字和环境变量展开后的字符串。
	// raw 是函数内的匿名结构体：只用于接收 YAML，不值得为每一层都新建一个类型。
	var raw struct {
		HTTPUpstreams  map[string]map[string]string `yaml:"http-upstreams"`
		Authentication Authentication               `yaml:"authentication"`
		QuotaNamespace string                       `yaml:"quota-namespace"`
		Server         struct {
			ListenAddress string `yaml:"listen-address"`
			CookieSecure  string `yaml:"cookie-secure"`
		} `yaml:"server"`
		Redis struct {
			Host     string `yaml:"host"`
			Port     string `yaml:"port"`
			Password string `yaml:"password"`
			Database string `yaml:"database"`
		} `yaml:"redis"`
		Dubbo struct {
			ApplicationName string `yaml:"application-name"`
			RegistryGroup   string `yaml:"registry-group"`
			Timeout         string `yaml:"timeout"`
		} `yaml:"dubbo"`
	}
	if err := bind(merged, &raw); err != nil {
		return Config{}, fmt.Errorf("装配网关配置: %w", err)
	}
	// 校验时只关心拆出的端口，所以用 _ 丢弃第一个返回值 host。
	_, listenPort, err := net.SplitHostPort(raw.Server.ListenAddress)
	if err != nil {
		return Config{}, fmt.Errorf("server.listen-address 必须是 host:port")
	}
	if _, err := parsePort(listenPort); err != nil {
		return Config{}, fmt.Errorf("server.listen-address 端口无效")
	}
	// 本地 HTTP 默认关闭；公网 HTTPS（即使在 Nginx 终止 TLS）必须显式开启。
	// 不信任请求自报的 X-Forwarded-Proto 来决定 Cookie 的安全属性。
	var cookieSecure bool
	if raw.Server.CookieSecure != "" {
		cookieSecure, err = strconv.ParseBool(raw.Server.CookieSecure)
		if err != nil {
			return Config{}, fmt.Errorf("server.cookie-secure 必须是布尔值")
		}
	}
	if raw.Authentication.Provider == "" {
		raw.Authentication.Provider = "session"
	}
	if raw.Authentication.Provider != "api-key" && len(raw.Authentication.APIKeys) > 0 {
		return Config{}, fmt.Errorf("仅 api-key 模式可配置 authentication.api-keys")
	}
	if raw.QuotaNamespace == "" {
		raw.QuotaNamespace = "gbm"
	}
	if strings.ContainsAny(raw.QuotaNamespace, ": \t\r\n") {
		return Config{}, fmt.Errorf("quota-namespace 无效")
	}
	redis := raw.Redis
	var port, database int
	if _, exists := merged["redis"]; exists {
		port, err = parsePort(redis.Port)
		if err != nil {
			return Config{}, fmt.Errorf("redis.port 无效")
		}
		database, err = strconv.Atoi(redis.Database)
		if redis.Host == "" || err != nil || database < 0 {
			return Config{}, fmt.Errorf("Redis host 不能为空，database 必须是非负整数")
		}
	} else if raw.Authentication.Provider == "session" {
		return Config{}, fmt.Errorf("session 认证需要 redis 配置，纯代理请显式设置 authentication.provider: none")
	}
	var timeout time.Duration
	if _, exists := merged["dubbo"]; exists {
		timeout, err = time.ParseDuration(raw.Dubbo.Timeout)
		if raw.Dubbo.ApplicationName == "" || raw.Dubbo.RegistryGroup == "" || err != nil || timeout < time.Millisecond {
			return Config{}, fmt.Errorf("dubbo 必须配置 application-name、registry-group 和不少于 1ms 的 timeout")
		}
	}
	// Config{字段: 值} 是结构体字面量，直接组装最终对象；nil 表示没有错误。
	return Config{
		HTTPUpstreams:  raw.HTTPUpstreams,
		Authentication: raw.Authentication,
		QuotaNamespace: raw.QuotaNamespace,
		ListenAddress:  raw.Server.ListenAddress,
		CookieSecure:   cookieSecure,
		Redis:          Redis{Host: redis.Host, Port: port, Password: redis.Password, Database: database},
		Dubbo: Dubbo{
			ApplicationName: raw.Dubbo.ApplicationName,
			RegistryGroup:   raw.Dubbo.RegistryGroup,
			Timeout:         timeout,
		},
	}, nil
}

// 小写开头的函数只在 config 包内可见，类似包内部的辅助方法。
func parsePort(value string) (int, error) {
	port, err := strconv.Atoi(value)
	if err != nil || port < 1 || port > 65535 {
		return 0, fmt.Errorf("端口必须在 1 到 65535 之间")
	}
	return port, nil
}

// bind 把通用 Map 绑定到一个具体结构体。target 实际传入的是结构体指针。
// 普通配置的字段映射由 YAML 库完成，不需要我们逐字段反射赋值。
func bind(document map[string]any, target any) error {
	expanded, err := expandValues(document)
	if err != nil {
		return err
	}
	// 展开后重新编码，防止密码中的冒号、换行等被当作 YAML 结构注入。
	data, err := yaml.Marshal(expanded)
	if err != nil {
		return err
	}
	return yaml.Unmarshal(data, target)
}
