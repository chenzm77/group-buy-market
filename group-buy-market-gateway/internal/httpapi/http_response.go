package httpapi

import (
	"net/http"
	"strings"
)

// response 是已经准备好的 HTTP 响应，不是发给客户端的 JSON 包装。
// 状态、头、Body 全部准备成功后才统一写回，避免半套 Cookie 或提前发出 200。
type response struct {
	status  int
	headers http.Header
	body    []byte
}

// writeResponse 提交已构建的完整响应；HTTP 代理和长连接由协议处理器直接传输。
func writeResponse(w http.ResponseWriter, result response) {
	private := strings.Contains(w.Header().Get("Cache-Control"), "private")
	for name, values := range result.headers {
		w.Header()[name] = append([]string(nil), values...)
	}
	if private {
		w.Header().Set("Cache-Control", "private, no-store")
		w.Header().Add("Vary", "Cookie")
	}
	w.WriteHeader(result.status)
	if len(result.body) != 0 {
		_, _ = w.Write(result.body)
	}
}
