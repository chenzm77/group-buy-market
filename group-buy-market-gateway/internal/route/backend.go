package route

import (
	"fmt"
	"net/url"
	"strings"
)

// Backend 是带协议标记的联合类型；一个目标只能选择一种协议配置。
type Backend struct {
	Type  string        `json:"type"`
	Dubbo *DubboBackend `json:"dubbo,omitempty"`
	HTTP  *HTTPBackend  `json:"http,omitempty"`
}

type DubboBackend struct {
	InterfaceName  string   `json:"interfaceName"`
	MethodName     string   `json:"methodName"`
	ParameterTypes []string `json:"parameterTypes"`
	DubboGroup     string   `json:"dubboGroup"`
	DubboVersion   string   `json:"dubboVersion"`
	TimeoutMS      int      `json:"timeoutMs,omitempty"`
}

// HTTPBackend 描述选中服务版本后如何调用这个 HTTP 接口。
type HTTPBackend struct {
	Path      string `json:"path"`
	Mode      string `json:"mode"`      // request、stream、websocket
	TimeoutMS int    `json:"timeoutMs"` // request 的总期限；长连接仅作为响应头/握手期限
}

func (backend Backend) validate() error {
	switch backend.Type {
	case "dubbo":
		if backend.Dubbo == nil || backend.HTTP != nil {
			return fmt.Errorf("dubbo backend 必须且只能提供 dubbo 配置")
		}
		dubboBackend := backend.Dubbo
		if dubboBackend.TimeoutMS < 0 || dubboBackend.TimeoutMS > 300000 {
			return fmt.Errorf("Dubbo timeoutMs 必须在 0..300000，0 继承默认值")
		}
		if !validText(dubboBackend.InterfaceName) || !validText(dubboBackend.MethodName) || len(dubboBackend.ParameterTypes) > 1 {
			return fmt.Errorf("RPC 接口无效，或参数不是零参数/单 DTO")
		}
		if !validText(dubboBackend.DubboVersion) {
			return fmt.Errorf("Dubbo 接口版本无效")
		}
		if strings.Contains(dubboBackend.DubboGroup, "${") || strings.Contains(dubboBackend.DubboVersion, "${") {
			return fmt.Errorf("Dubbo 坐标包含未解析占位符")
		}
		for _, parameterType := range dubboBackend.ParameterTypes {
			if !validText(parameterType) {
				return fmt.Errorf("参数类型不能为空")
			}
		}
	case "http":
		if backend.HTTP == nil || backend.Dubbo != nil {
			return fmt.Errorf("http backend 必须且只能提供 http 配置")
		}
		httpBackend := backend.HTTP
		targetURL, err := url.ParseRequestURI(httpBackend.Path)
		if err != nil || strings.ContainsAny(httpBackend.Path, "?#") || !strings.HasPrefix(httpBackend.Path, "/") || strings.HasPrefix(httpBackend.Path, "//") || targetURL.RawQuery != "" || targetURL.Fragment != "" {
			return fmt.Errorf("HTTP 目标 path 必须为绝对路径")
		}
		switch httpBackend.Mode {
		case "request", "stream", "websocket":
		default:
			return fmt.Errorf("未知 HTTP 执行模式: %s", httpBackend.Mode)
		}
		if httpBackend.TimeoutMS < 1 || httpBackend.TimeoutMS > 300000 {
			return fmt.Errorf("HTTP timeoutMs 必须在 1..300000")
		}
	default:
		return fmt.Errorf("未知后端协议: %s", backend.Type)
	}
	return nil
}
