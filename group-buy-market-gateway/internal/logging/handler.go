// Package logging 提供统一 JSON 日志、OTel 关联和可选的异步 ES 投递。
package logging

import (
	"context"
	"fmt"
	"io"
	"log/slog"
	"os"
	"strings"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"
	"go.opentelemetry.io/otel/trace"
)

type Logger struct {
	Logger *slog.Logger
	bulk   *bulkWriter
}

// New 在程序入口调用一次。所有业务包继续使用 slog，不依赖 ES 客户端。
func New(settings config.Logging, resource config.OTel) *Logger {
	return newLogger(settings, resource, os.Stdout, os.Stderr)
}

func newLogger(settings config.Logging, resource config.OTel, console, diagnostic io.Writer) *Logger {
	result := &Logger{}
	output := console
	if settings.Elasticsearch {
		result.bulk = newBulkWriter(settings, diagnostic)
		output = io.MultiWriter(console, result.bulk)
	}
	jsonHandler := slog.NewJSONHandler(output, &slog.HandlerOptions{
		Level: settings.Level,
		ReplaceAttr: func(_ []string, attr slog.Attr) slog.Attr {
			switch attr.Key {
			case slog.TimeKey:
				return slog.Time("@timestamp", attr.Value.Time().UTC())
			case slog.MessageKey:
				attr.Key = "message"
			case "error":
				// SDK 错误可能包含请求参数、凭证或远端响应，只输出类型；事件本身说明故障位置。
				if err, ok := attr.Value.Any().(error); ok {
					return slog.String("errorType", fmt.Sprintf("%T", err))
				}
			}
			key := strings.ToLower(attr.Key)
			for _, sensitive := range []string{"password", "token", "cookie", "authorization", "phone", "sessionid", "body", "query"} {
				if strings.Contains(key, sensitive) {
					return slog.String(attr.Key, "[REDACTED]")
				}
			}
			return attr
		},
	}).WithAttrs([]slog.Attr{
		slog.String("serviceName", resource.ServiceName), slog.String("environment", resource.Environment),
		slog.String("logger_name", "gateway"),
	})
	result.Logger = slog.New(&contextHandler{base: jsonHandler})
	return result
}

func (l *Logger) Close(ctx context.Context) error {
	if l.bulk != nil {
		return l.bulk.Close(ctx)
	}
	return nil
}

// Context 不由 slog 自动解析：在日志进入异步队列前，提取并固定 traceId/spanId。
// 记录 With/WithGroup 的装配顺序，让链路字段始终位于 JSON 顶层，不被业务分组包进去。
type handlerOperation struct {
	attrs []slog.Attr
	group string
}

type contextHandler struct {
	base slog.Handler
	ops  []handlerOperation
}

func (h *contextHandler) Enabled(ctx context.Context, level slog.Level) bool {
	return h.base.Enabled(ctx, level)
}

func (h *contextHandler) Handle(ctx context.Context, record slog.Record) error {
	next := h.base
	span := trace.SpanContextFromContext(ctx)
	if span.IsValid() {
		next = next.WithAttrs([]slog.Attr{
			slog.String("traceId", span.TraceID().String()), slog.String("spanId", span.SpanID().String()),
		})
	}
	for _, op := range h.ops {
		if op.group != "" {
			next = next.WithGroup(op.group)
		} else {
			next = next.WithAttrs(op.attrs)
		}
	}
	return next.Handle(ctx, record)
}

func (h *contextHandler) WithAttrs(attrs []slog.Attr) slog.Handler {
	return h.append(handlerOperation{attrs: append([]slog.Attr(nil), attrs...)})
}

func (h *contextHandler) WithGroup(name string) slog.Handler {
	if name == "" {
		return h
	}
	return h.append(handlerOperation{group: name})
}

func (h *contextHandler) append(op handlerOperation) *contextHandler {
	ops := append([]handlerOperation(nil), h.ops...)
	return &contextHandler{base: h.base, ops: append(ops, op)}
}

// 与 Java 的每日索引一致，按事件发生时间（不是补发时间）选择 UTC 日期。
func dailyIndex(timestamp time.Time) string {
	return "gbm-app-logs-" + timestamp.UTC().Format("2006.01.02")
}
