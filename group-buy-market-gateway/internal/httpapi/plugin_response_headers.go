package httpapi

import (
	"encoding/json"
	"fmt"
	"net/http"
	"strings"
)

// set-response-headers.v1 在路由装配时校验响应头，请求执行时按配置写入。
func compileSetResponseHeadersPlugin(rawConfig json.RawMessage) (responsePlugin, error) {
	var config struct {
		Set map[string]string `json:"set"`
	}
	if err := decodeConfig(rawConfig, &config); err != nil {
		return nil, err
	}
	if len(config.Set) == 0 {
		return nil, fmt.Errorf("必须提供响应头 set")
	}
	for headerName, headerValue := range config.Set {
		if !validHeader(headerName) || strings.ContainsAny(headerValue, "\r\n") || protectedHeader(headerName) {
			return nil, fmt.Errorf("不允许配置响应头 %s", headerName)
		}
	}
	return func(headers http.Header) {
		for headerName, headerValue := range config.Set {
			headers.Set(headerName, headerValue)
		}
	}, nil
}

func validHeader(headerName string) bool {
	if headerName == "" {
		return false
	}
	for _, char := range headerName {
		if !(char >= 'a' && char <= 'z' || char >= 'A' && char <= 'Z' || char >= '0' && char <= '9' || strings.ContainsRune("!#$%&'*+-.^_`|~", char)) {
			return false
		}
	}
	return true
}

func protectedHeader(headerName string) bool {
	switch strings.ToLower(headerName) {
	case "connection", "upgrade", "transfer-encoding", "content-length", "trailer", "keep-alive", "proxy-connection", "set-cookie":
		return true
	}
	return false
}
