package telemetry

import (
	"context"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"
	"go.opentelemetry.io/otel"
	"go.opentelemetry.io/otel/attribute"
	"go.opentelemetry.io/otel/baggage"
	"go.opentelemetry.io/otel/trace"
	collector "go.opentelemetry.io/proto/otlp/collector/trace/v1"
	"google.golang.org/protobuf/proto"
)

func TestHTTPRootOTLPExportAndPrometheus(t *testing.T) {
	requests := make(chan *collector.ExportTraceServiceRequest, 4)
	endpoint := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/v1/traces" || r.Header.Get("Content-Type") != "application/x-protobuf" {
			t.Error("wrong OTLP request")
		}
		body, _ := io.ReadAll(r.Body)
		var payload collector.ExportTraceServiceRequest
		if err := proto.Unmarshal(body, &payload); err != nil {
			t.Error(err)
		}
		requests <- &payload
		w.Header().Set("Content-Type", "application/x-protobuf")
	}))
	defer endpoint.Close()
	oldTrace, oldMetrics, oldPropagator := otel.GetTracerProvider(), otel.GetMeterProvider(), otel.GetTextMapPropagator()
	defer func() {
		otel.SetTracerProvider(oldTrace)
		otel.SetMeterProvider(oldMetrics)
		otel.SetTextMapPropagator(oldPropagator)
	}()
	tel, err := New(context.Background(), config.OTel{ServiceName: "gateway-test", ServiceVersion: "test", Environment: "test", TracesEndpoint: endpoint.URL + "/v1/traces", SampleRatio: 1, MetricsAddress: "127.0.0.1:0"})
	if err != nil {
		t.Fatal(err)
	}
	defer func() {
		ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
		defer cancel()
		if err := tel.Close(ctx); err != nil {
			t.Error(err)
		}
	}()
	var root trace.SpanContext
	h := HTTP(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		root = trace.SpanContextFromContext(r.Context())
		if !root.IsValid() || root.IsRemote() {
			t.Error("missing local server span")
		}
		if baggage.FromContext(r.Context()).Len() != 0 {
			t.Error("trusted external baggage")
		}
		_, span := otel.Tracer("test").Start(r.Context(), "child", trace.WithAttributes(attribute.String("test", "value")))
		span.End()
		w.WriteHeader(http.StatusNoContent)
	}))
	r := httptest.NewRequest("GET", "/api/test?phone=secret", nil)
	r.Header.Set("traceparent", "00-11111111111111111111111111111111-2222222222222222-01")
	r.Header.Set("baggage", "private=secret")
	h.ServeHTTP(httptest.NewRecorder(), r)
	if root.TraceID().String() == "11111111111111111111111111111111" {
		t.Fatal("trusted public trace identity")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	if err := tel.traces.ForceFlush(ctx); err != nil {
		t.Fatal(err)
	}
	select {
	case payload := <-requests:
		count := 0
		for _, resource := range payload.ResourceSpans {
			for _, scope := range resource.ScopeSpans {
				for _, span := range scope.Spans {
					count++
					rootID := root.TraceID()
					if string(span.TraceId) != string(rootID[:]) {
						t.Error("broken parent trace")
					}
					if span.Name == "child" {
						parentID := root.SpanID()
						if string(span.ParentSpanId) != string(parentID[:]) {
							t.Error("broken child parent")
						}
					}
					for _, attr := range span.Attributes {
						if strings.Contains(attr.Value.GetStringValue(), "secret") {
							t.Error("HTTP query leaked into span")
						}
					}
				}
			}
		}
		if count != 2 {
			t.Fatalf("span count=%d", count)
		}
	case <-time.After(3 * time.Second):
		t.Fatal("no OTLP payload")
	}
	response, err := http.Get("http://" + tel.server.Addr + "/metrics")
	if err != nil {
		t.Fatal(err)
	}
	defer response.Body.Close()
	metrics, _ := io.ReadAll(response.Body)
	if response.StatusCode != 200 || !strings.Contains(string(metrics), "go_goroutine_count") || !strings.Contains(string(metrics), "http_server_request_duration_seconds") {
		t.Fatalf("missing basic metrics: %s", metrics)
	}
}
