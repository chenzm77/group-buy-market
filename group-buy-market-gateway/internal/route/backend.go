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
}

// HTTPBackend 描述选中服务版本后如何调用这个 HTTP 接口。
type HTTPBackend struct {
	Path      string `json:"path"`
	Mode      string `json:"mode"`      // request、stream、websocket
	TimeoutMS int    `json:"timeoutMs"` // request 的总期限；长连接仅作为响应头/握手期限
}

func (b Backend) validate() error {
	switch b.Type {
	case "dubbo":
		if b.Dubbo == nil || b.HTTP != nil {
			return fmt.Errorf("dubbo backend 必须且只能提供 dubbo 配置")
		}
		d := b.Dubbo
		if !validText(d.InterfaceName) || !validText(d.MethodName) || len(d.ParameterTypes) > 1 {
			return fmt.Errorf("RPC 接口无效，或参数不是零参数/单 DTO")
		}
		if strings.Contains(d.DubboGroup, "${") || strings.Contains(d.DubboVersion, "${") {
			return fmt.Errorf("Dubbo 坐标包含未解析占位符")
		}
		for _, t := range d.ParameterTypes {
			if !validText(t) {
				return fmt.Errorf("参数类型不能为空")
			}
		}
	case "http":
		if b.HTTP == nil || b.Dubbo != nil {
			return fmt.Errorf("http backend 必须且只能提供 http 配置")
		}
		h := b.HTTP
		u, err := url.ParseRequestURI(h.Path)
		if err != nil || strings.ContainsAny(h.Path, "?#") || !strings.HasPrefix(h.Path, "/") || strings.HasPrefix(h.Path, "//") || u.RawQuery != "" || u.Fragment != "" {
			return fmt.Errorf("HTTP 目标 path 必须为绝对路径")
		}
		switch h.Mode {
		case "request", "stream", "websocket":
		default:
			return fmt.Errorf("未知 HTTP 执行模式: %s", h.Mode)
		}
		if h.TimeoutMS < 1 || h.TimeoutMS > 300000 {
			return fmt.Errorf("HTTP timeoutMs 必须在 1..300000")
		}
	default:
		return fmt.Errorf("未知后端协议: %s", b.Type)
	}
	return nil
}
