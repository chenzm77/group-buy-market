// Package telemetry 在启动时装配一套 SDK：Trace 直发 Jaeger，Metrics 提供独立内网端口。
package telemetry

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"net"
	"net/http"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"
	prom "github.com/prometheus/client_golang/prometheus"
	"github.com/prometheus/client_golang/prometheus/promhttp"
	"go.opentelemetry.io/contrib/instrumentation/net/http/otelhttp"
	"go.opentelemetry.io/contrib/instrumentation/runtime"
	"go.opentelemetry.io/otel"
	"go.opentelemetry.io/otel/attribute"
	"go.opentelemetry.io/otel/exporters/otlp/otlptrace/otlptracehttp"
	"go.opentelemetry.io/otel/exporters/prometheus"
	"go.opentelemetry.io/otel/propagation"
	sdkmetric "go.opentelemetry.io/otel/sdk/metric"
	"go.opentelemetry.io/otel/sdk/resource"
	sdktrace "go.opentelemetry.io/otel/sdk/trace"
	"go.opentelemetry.io/otel/trace"
)

type Telemetry struct {
	traces  *sdktrace.TracerProvider
	metrics *sdkmetric.MeterProvider
	server  *http.Server
	done    chan struct{}
}

func New(ctx context.Context, settings config.OTel) (*Telemetry, error) {
	exporter, err := otlptracehttp.New(ctx,
		otlptracehttp.WithEndpointURL(settings.TracesEndpoint), otlptracehttp.WithTimeout(3*time.Second))
	if err != nil {
		return nil, fmt.Errorf("创建 OTLP Trace 导出器: %w", err)
	}
	res := resource.NewSchemaless(
		attribute.String("service.name", settings.ServiceName),
		attribute.String("service.namespace", "group-buy-market"),
		attribute.String("service.version", settings.ServiceVersion),
		attribute.String("deployment.environment.name", settings.Environment),
	)
	t := &Telemetry{traces: sdktrace.NewTracerProvider(
		sdktrace.WithResource(res),
		sdktrace.WithSampler(sdktrace.ParentBased(sdktrace.TraceIDRatioBased(settings.SampleRatio))),
		sdktrace.WithBatcher(exporter, sdktrace.WithMaxQueueSize(2048), sdktrace.WithBatchTimeout(time.Second)),
	)}
	registry := prom.NewRegistry() // 独立注册表，避免与 Dubbo/Nacos 内部指标重复注册。
	metricExporter, err := prometheus.New(prometheus.WithRegisterer(registry))
	if err != nil {
		_ = t.traces.Shutdown(ctx)
		return nil, err
	}
	t.metrics = sdkmetric.NewMeterProvider(sdkmetric.WithResource(res), sdkmetric.WithReader(metricExporter))
	if err := runtime.Start(runtime.WithMeterProvider(t.metrics)); err != nil {
		_ = t.Close(ctx)
		return nil, fmt.Errorf("初始化 Go runtime 指标: %w", err)
	}
	listener, err := net.Listen("tcp", settings.MetricsAddress)
	if err != nil {
		_ = t.Close(ctx)
		return nil, fmt.Errorf("创建 Metrics 监听器: %w", err)
	}
	mux := http.NewServeMux()
	mux.Handle("GET /metrics", promhttp.HandlerFor(registry, promhttp.HandlerOpts{Timeout: 5 * time.Second}))
	t.server = &http.Server{Addr: listener.Addr().String(), Handler: mux, ReadHeaderTimeout: 3 * time.Second, WriteTimeout: 10 * time.Second, IdleTimeout: time.Minute}
	t.done = make(chan struct{})
	go func() {
		defer close(t.done)
		if err := t.server.Serve(listener); err != nil && !errors.Is(err, http.ErrServerClosed) {
			slog.Error("网关 Metrics 服务停止", "error", err)
		}
	}()
	otel.SetTracerProvider(t.traces)
	otel.SetMeterProvider(t.metrics)
	otel.SetTextMapPropagator(propagation.NewCompositeTextMapPropagator(propagation.TraceContext{}, propagation.Baggage{}))
	// 导出失败不传播到业务请求，也不输出可能含远端响应的 SDK 错误原文。
	otel.SetErrorHandler(otel.ErrorHandlerFunc(func(err error) { slog.Warn("OTel 后台上报或采集失败", "error", err) }))
	slog.Info("网关 OTel 已初始化", "metricsAddress", listener.Addr().String())
	return t, nil
}

// HTTP 只包装现有 Handler，不改变身份/限流/响应流程。
// 公网请求在网关建立新根：既忽略外部 traceparent，也不采纳外部 baggage。
func HTTP(next http.Handler) http.Handler {
	return otelhttp.NewHandler(next, "gateway",
		otelhttp.WithServerName("group-buy-market-gateway"), // 不以公网自报 Host 制造指标维度。
		otelhttp.WithPropagators(propagation.NewCompositeTextMapPropagator()),
		otelhttp.WithSpanOptions(trace.WithNewRoot()),
	)
}

// main 在 HTTP 排空、Redis/Dubbo 退出后调用；使用独立、未取消且有期限的 Context。
func (t *Telemetry) Close(ctx context.Context) error {
	var err error
	if t.server != nil {
		if stopErr := t.server.Shutdown(ctx); stopErr != nil {
			_ = t.server.Close()
			err = stopErr
		}
		<-t.done
	}
	if t.metrics != nil {
		err = errors.Join(err, t.metrics.Shutdown(ctx))
	}
	if t.traces != nil {
		err = errors.Join(err, t.traces.Shutdown(ctx))
	}
	return err
}
