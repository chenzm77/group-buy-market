package logging

import (
	"bufio"
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"os"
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
	l.Logger.With("targetService", "user").With("targetVersion", "1.1.0").InfoContext(logContext(), "请求完成",
		"status", 200, "refreshToken", "secret", "phone", "13800000000", "error", errors.New("upstream-secret"))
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
	if event["status"] != float64(200) || event["targetService"] != "user" || event["targetVersion"] != "1.1.0" || event["errorType"] != "*errors.errorString" {
		t.Fatalf("missing flat request fields: %s", output.Bytes())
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
	if event["targetService"] != nil || event["targetVersion"] != nil {
		t.Fatal("derived logger changed the original logger")
	}
}

func TestFlatLogsMatchElasticsearchTemplate(t *testing.T) {
	data, err := os.ReadFile("../../../deploy/elasticsearch/templates/application-log-template.json")
	if err != nil {
		t.Fatal(err)
	}
	var template struct {
		Template struct {
			Mappings struct {
				Properties map[string]struct{ Type string }
			}
		}
	}
	if err := json.Unmarshal(data, &template); err != nil {
		t.Fatal(err)
	}
	for _, test := range []struct {
		name string
		ctx  context.Context
		args []any
	}{
		{"startup", context.Background(), nil},
		{"request", logContext(), []any{
			"event", "gateway.request.completed", "httpMethod", "POST", "path", "/api/orders/create",
			"status", 200, "durationMs", 1.25, "responseBytes", 128,
			"targetService", "group-buy-market-order", "targetVersion", "1.1.0",
		}},
		{"rpc-error", logContext(), []any{
			"path", "/api/orders/create", "rpcMethod", "createOrder", "errorCode", "STOCK_NOT_ENOUGH",
			"errorCategory", "CONFLICT", "error", errors.New("upstream-secret"),
		}},
		{"configuration", context.Background(), []any{"dataId", "group-buy-market-order-gateway-api-1.1.0.json"}},
	} {
		t.Run(test.name, func(t *testing.T) {
			var output bytes.Buffer
			logger := newLogger(config.Logging{}, config.OTel{ServiceName: "gateway", Environment: "test"}, &output, io.Discard)
			logger.Logger.InfoContext(test.ctx, test.name, test.args...)
			var event map[string]any
			decoder := json.NewDecoder(&output)
			decoder.UseNumber()
			if err := decoder.Decode(&event); err != nil {
				t.Fatal(err)
			}
			for key, value := range event {
				mapping, found := template.Template.Mappings.Properties[key]
				if !found {
					t.Errorf("log field %q has no ES mapping", key)
					continue
				}
				var valid bool
				switch mapping.Type {
				case "keyword", "text":
					_, valid = value.(string)
				case "date":
					if timestamp, ok := value.(string); ok {
						_, err := time.Parse(time.RFC3339Nano, timestamp)
						valid = err == nil
					}
				case "integer", "long":
					if number, ok := value.(json.Number); ok {
						_, err := number.Int64()
						valid = err == nil
					}
				case "double":
					_, valid = value.(json.Number)
				}
				if !valid {
					t.Errorf("log field %q (%T) does not match ES type %q", key, value, mapping.Type)
				}
			}
		})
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
	logger := l.Logger.With("targetService", "user")
	var tasks sync.WaitGroup
	for i := byte(1); i <= 20; i++ {
		tasks.Go(func() {
			span := trace.NewSpanContext(trace.SpanContextConfig{TraceID: trace.TraceID{i}, SpanID: trace.SpanID{i}})
			ctx := trace.ContextWithSpanContext(context.Background(), span)
			logger.InfoContext(ctx, "并发请求", "expectedTrace", span.TraceID().String())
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
