package httpapi

import (
	"encoding/json"
	"fmt"
	"net/http"
	"strings"
)

// set-response-headers.v1 在路由装配时校验响应头，请求执行时按配置写入。
func compileSetResponseHeadersPlugin(raw json.RawMessage) (responsePlugin, error) {
	var config struct {
		Set map[string]string `json:"set"`
	}
	if err := decodeConfig(raw, &config); err != nil {
		return nil, err
	}
	if len(config.Set) == 0 {
		return nil, fmt.Errorf("必须提供响应头 set")
	}
	for k, v := range config.Set {
		if !validHeader(k) || strings.ContainsAny(v, "\r\n") || protectedHeader(k) {
			return nil, fmt.Errorf("不允许配置响应头 %s", k)
		}
	}
	return func(h http.Header) {
		for k, v := range config.Set {
			h.Set(k, v)
		}
	}, nil
}

func validHeader(s string) bool {
	if s == "" {
		return false
	}
	for _, c := range s {
		if !(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || strings.ContainsRune("!#$%&'*+-.^_`|~", c)) {
			return false
		}
	}
	return true
}

func protectedHeader(s string) bool {
	switch strings.ToLower(s) {
	case "connection", "upgrade", "transfer-encoding", "content-length", "trailer", "keep-alive", "proxy-connection", "set-cookie":
		return true
	}
	return false
}
