package logging

import (
	"bufio"
	"bytes"
	"context"
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"
	"go.opentelemetry.io/otel/trace"
)

func logContext() context.Context {
	return trace.ContextWithSpanContext(context.Background(), trace.NewSpanContext(trace.SpanContextConfig{
		TraceID: trace.TraceID{1}, SpanID: trace.SpanID{2}, TraceFlags: trace.FlagsSampled,
	}))
}

func TestJSONTraceCorrelationAndRedaction(t *testing.T) {
	var output bytes.Buffer
	l := newLogger(config.Logging{Level: slog.LevelInfo}, config.OTel{ServiceName: "gateway", Environment: "test"}, &output, io.Discard)
	l.Logger.With("component", "http").WithGroup("operation").InfoContext(logContext(), "请求完成",
		"status", 200, "refreshToken", "secret", "phone", "13800000000")
	var event map[string]any
	if err := json.Unmarshal(output.Bytes(), &event); err != nil {
		t.Fatal(err)
	}
	if event["traceId"] != trace.SpanContextFromContext(logContext()).TraceID().String() || event["spanId"] == nil || event["serviceName"] != "gateway" {
		t.Fatalf("missing root-level correlation fields: %s", output.Bytes())
	}
	if strings.Contains(output.String(), "secret") || strings.Contains(output.String(), "13800000000") {
		t.Fatal("credentials leaked")
	}
	if event["operation"].(map[string]any)["status"] != float64(200) {
		t.Fatal("group lost")
	}
	output.Reset()
	l.Logger.DebugContext(logContext(), "不应输出")
	if output.Len() != 0 {
		t.Fatal("level filter ignored")
	}
	l.Logger.Info("启动完成")
	event = map[string]any{}
	_ = json.Unmarshal(output.Bytes(), &event)
	if event["traceId"] != nil || event["spanId"] != nil {
		t.Fatal("startup log inherited another request")
	}
}

func TestElasticsearchBulkFlushAndPartialFailure(t *testing.T) {
	for _, partialFailure := range []bool{false, true} {
		t.Run(map[bool]string{true: "partial-error", false: "success"}[partialFailure], func(t *testing.T) {
			received := make(chan string, 2)
			endpoint := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
				user, password, _ := r.BasicAuth()
				if r.URL.Path != "/_bulk" || r.Header.Get("Content-Type") != "application/x-ndjson" || user != "logger" || password != "test-secret" {
					t.Error("incorrect Bulk request")
				}
				body, _ := io.ReadAll(r.Body)
				received <- string(body)
				w.Header().Set("Content-Type", "application/json")
				_ = json.NewEncoder(w).Encode(map[string]bool{"errors": partialFailure})
			}))
			defer endpoint.Close()
			var output bytes.Buffer
			l := newLogger(config.Logging{Level: slog.LevelDebug, Elasticsearch: true, BulkURL: endpoint.URL + "/_bulk", Username: "logger", Password: "test-secret"},
				config.OTel{ServiceName: "gateway", Environment: "test"}, &output, io.Discard)
			l.Logger.InfoContext(logContext(), "完成", "event", "gateway.request.completed")
			ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
			defer cancel()
			if err := l.Close(ctx); err != nil {
				t.Fatal(err)
			}
			scanner := bufio.NewScanner(strings.NewReader(<-received))
			if !scanner.Scan() || !strings.Contains(scanner.Text(), dailyIndex(time.Now())) {
				t.Fatal("wrong daily index")
			}
			if !scanner.Scan() || !strings.Contains(scanner.Text(), `"traceId"`) {
				t.Fatal("missing stored trace fields")
			}
			if partialFailure && l.bulk.dropped.Load() != 1 {
				t.Fatal("HTTP 200 partial failure was treated as success")
			}
		})
	}
}

func TestESQueueIsBoundedAndCopiesRecord(t *testing.T) {
	w := &bulkWriter{queue: make(chan []byte, 1)}
	data := []byte("original")
	_, _ = w.Write(data)
	data[0] = 'X'
	_, _ = w.Write(data) // 满队列直接丢弃，不等待 ES。
	_, _ = w.Write(make([]byte, maxLogBytes+1))
	if string(<-w.queue) != "original" || w.dropped.Load() != 2 {
		t.Fatal("unbounded queue or aliased buffer")
	}
}

func TestConcurrentRequestContextsDoNotMix(t *testing.T) {
	var output bytes.Buffer // JSONHandler 自己串行化写入；读取发生在所有写入结束后。
	l := newLogger(config.Logging{Level: slog.LevelInfo}, config.OTel{ServiceName: "gateway"}, &output, io.Discard)
	var tasks sync.WaitGroup
	for i := byte(1); i <= 20; i++ {
		tasks.Go(func() {
			span := trace.NewSpanContext(trace.SpanContextConfig{TraceID: trace.TraceID{i}, SpanID: trace.SpanID{i}})
			ctx := trace.ContextWithSpanContext(context.Background(), span)
			l.Logger.InfoContext(ctx, "并发请求", "expectedTrace", span.TraceID().String())
		})
	}
	tasks.Wait()
	scanner := bufio.NewScanner(&output)
	count := 0
	for scanner.Scan() {
		var event map[string]any
		if err := json.Unmarshal(scanner.Bytes(), &event); err != nil {
			t.Fatal(err)
		}
		if event["traceId"] != event["expectedTrace"] {
			t.Fatal("request Context leaked across goroutines")
		}
		count++
	}
	if count != 20 {
		t.Fatalf("logs=%d", count)
	}
}
