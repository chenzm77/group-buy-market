package httpapi

import (
	"bufio"
	"net"
	"net/http"
)

// 保留标准库的 Flush/Hijack 能力；流式通道的统计不依赖完整 body。
type responseWriter struct {
	http.ResponseWriter
	status  int
	aborted bool
	size    int64
}

func (w *responseWriter) Unwrap() http.ResponseWriter {
	return w.ResponseWriter
}
func (w *responseWriter) WriteHeader(status int) {
	if status >= 100 && status < 200 && status != 101 {
		w.ResponseWriter.WriteHeader(status)
		return
	}
	if w.status != 0 {
		return
	}
	w.status = status
	w.ResponseWriter.WriteHeader(status)
}
func (w *responseWriter) Write(p []byte) (int, error) {
	if w.status == 0 {
		w.WriteHeader(200)
	}
	n, err := w.ResponseWriter.Write(p)
	w.size += int64(n)
	return n, err
}
func (w *responseWriter) FlushError() error {
	if w.status == 0 {
		w.WriteHeader(200)
	}
	return http.NewResponseController(w.ResponseWriter).Flush()
}
func (w *responseWriter) Flush() {
	_ = w.FlushError()
}
func (w *responseWriter) Hijack() (net.Conn, *bufio.ReadWriter, error) {
	c, r, err := http.NewResponseController(w.ResponseWriter).Hijack()
	if err == nil {
		w.status = 101
	}
	return c, r, err
}
