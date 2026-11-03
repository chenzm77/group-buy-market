package config

import (
	"log/slog"
	"path/filepath"
	"testing"
)

func TestRepositoryObservabilityConfiguration(t *testing.T) {
	t.Setenv("OTEL_SERVICE_NAME", "group-buy-market-gateway")
	t.Setenv("APP_ENV", "test")
	t.Setenv("LOG_LEVEL", "DEBUG")
	t.Setenv("LOG_ES_ENABLED", "true")
	t.Setenv("LOG_ES_URL", "http://elasticsearch:9200/_bulk")
	t.Setenv("OTEL_EXPORTER_OTLP_TRACES_ENDPOINT", "http://jaeger:4318/v1/traces")
	t.Setenv("GATEWAY_METRICS_ADDRESS", "0.0.0.0:9464")
	path := filepath.Join("..", "..", "..", "deploy", "observability", "otel", "gateway.yaml")
	settings, err := LoadObservability(path)
	if err != nil {
		t.Fatal(err)
	}
	if settings.Logging.Level != slog.LevelDebug || !settings.Logging.Elasticsearch || settings.OTel.Environment != "test" ||
		settings.OTel.MetricsAddress != "0.0.0.0:9464" || settings.OTel.TracesEndpoint != "http://jaeger:4318/v1/traces" {
		t.Fatalf("configuration not bound correctly: %+v", settings)
	}
	for key, value := range map[string]string{
		"OTEL_TRACES_SAMPLER_ARG": "NaN", "LOG_LEVEL": "not-a-level", "LOG_ES_ENABLED": "maybe",
		"GATEWAY_METRICS_ADDRESS": "bad", "OTEL_EXPORTER_OTLP_TRACES_ENDPOINT": "http://user:secret@host/v1/traces",
	} {
		t.Run(key, func(t *testing.T) {
			t.Setenv(key, value)
			if _, err := LoadObservability(path); err == nil {
				t.Fatal("invalid configuration accepted")
			}
		})
	}
}
