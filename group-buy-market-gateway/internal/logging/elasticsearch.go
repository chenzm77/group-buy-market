package logging

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"sync"
	"sync/atomic"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"
)

const (
	logQueueSize = 1024
	logBatchSize = 100
	maxLogBytes  = 16 * 1024
)

// bulkWriter 是进程内 Appender，不是可靠消息系统：队列满/ES 故障时丢弃，绝不阻塞业务等 ES。
// channel 有硬容量，单条也有大小限制，防止 ES 不可用时待发送数据无限增长。
type bulkWriter struct {
	settings   config.Logging
	client     *http.Client
	diagnostic io.Writer
	queue      chan []byte
	done       chan struct{}
	cancel     context.CancelFunc
	mu         sync.RWMutex
	closed     bool
	dropped    atomic.Uint64
}

func newBulkWriter(settings config.Logging, diagnostic io.Writer) *bulkWriter {
	ctx, cancel := context.WithCancel(context.Background())
	w := &bulkWriter{settings: settings, diagnostic: diagnostic,
		client: &http.Client{Timeout: 2 * time.Second, Transport: &http.Transport{
			Proxy: http.ProxyFromEnvironment, MaxIdleConns: 2, MaxIdleConnsPerHost: 2,
			IdleConnTimeout: time.Minute,
		}, CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }},
		queue: make(chan []byte, logQueueSize), done: make(chan struct{}), cancel: cancel}
	go w.run(ctx)
	return w
}

func (w *bulkWriter) Write(data []byte) (int, error) {
	w.mu.RLock()
	defer w.mu.RUnlock()
	if w.closed || len(data) > maxLogBytes {
		w.dropped.Add(1)
		return len(data), nil
	}
	// JSONHandler 会复用自己的缓冲区；必须复制后再交给后台 goroutine。
	select {
	case w.queue <- bytes.Clone(data):
	default:
		w.dropped.Add(1)
	}
	return len(data), nil
}

func (w *bulkWriter) run(ctx context.Context) {
	defer close(w.done)
	defer w.client.CloseIdleConnections()
	ticker := time.NewTicker(250 * time.Millisecond)
	defer ticker.Stop()
	batch := make([][]byte, 0, logBatchSize)
	var lastWarning time.Time
	flush := func() {
		if len(batch) != 0 {
			if err := w.send(ctx, batch); err != nil {
				w.dropped.Add(uint64(len(batch)))
			}
			clear(batch)
			batch = batch[:0]
		}
		if count := w.dropped.Load(); count > 0 && time.Since(lastWarning) >= 30*time.Second {
			// 不能调用 slog，否则会递归写入正在失败的 ES Appender；不输出 ES 响应或账号。
			fmt.Fprintf(w.diagnostic, "gateway ES 日志丢弃或未确认，累计=%d；业务不受阻塞\n", count)
			lastWarning = time.Now()
		}
	}
	for {
		select {
		case <-ctx.Done():
			return
		case data, open := <-w.queue:
			if !open {
				flush()
				return
			}
			batch = append(batch, data)
			if len(batch) == logBatchSize {
				flush()
			}
		case <-ticker.C:
			flush()
		}
	}
}

func (w *bulkWriter) send(ctx context.Context, batch [][]byte) error {
	var payload bytes.Buffer
	for _, data := range batch {
		var event struct {
			Timestamp time.Time `json:"@timestamp"`
		}
		if err := json.Unmarshal(data, &event); err != nil {
			return err
		}
		// 索引名完全由本地日期规则生成，不把请求中的值当作 ES 元数据。
		fmt.Fprintf(&payload, "{\"index\":{\"_index\":%q}}\n", dailyIndex(event.Timestamp))
		payload.Write(bytes.TrimSpace(data))
		payload.WriteByte('\n')
	}
	request, err := http.NewRequestWithContext(ctx, http.MethodPost, w.settings.BulkURL, &payload)
	if err != nil {
		return err
	}
	request.Header.Set("Content-Type", "application/x-ndjson")
	if w.settings.Username != "" {
		request.SetBasicAuth(w.settings.Username, w.settings.Password)
	}
	response, err := w.client.Do(request)
	if err != nil {
		return err
	}
	defer response.Body.Close()
	if response.StatusCode < 200 || response.StatusCode >= 300 {
		return fmt.Errorf("ES Bulk HTTP %d", response.StatusCode)
	}
	// Bulk 的 HTTP 200 也可能有单条失败，不能只检查 HTTP 状态。
	var result struct {
		Errors *bool `json:"errors"`
	}
	if err := json.NewDecoder(io.LimitReader(response.Body, 1<<20)).Decode(&result); err != nil {
		return err
	}
	if result.Errors == nil || *result.Errors {
		return fmt.Errorf("ES Bulk 包含失败条目")
	}
	return nil
}

func (w *bulkWriter) Close(ctx context.Context) error {
	w.mu.Lock()
	if !w.closed {
		w.closed = true
		close(w.queue)
	}
	w.mu.Unlock()
	select {
	case <-w.done:
		w.cancel()
		return nil
	case <-ctx.Done():
		w.cancel() // 取消在途 HTTP，不让退出被 ES 故障无限拖住。
		return ctx.Err()
	}
}
