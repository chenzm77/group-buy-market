package config

import (
	"fmt"
	"log/slog"
	"net"
	"net/url"
	"os"
	"strconv"
	"strings"
)

// Observability 独立于 Nacos：在创建配置客户端之前初始化，启动失败也有统一日志。
// 这是 Go 程序主动读取的 YAML，不是 Java Agent 的 properties。
type Observability struct {
	OTel    OTel
	Logging Logging
}

type OTel struct {
	ServiceName    string
	ServiceVersion string
	Environment    string
	TracesEndpoint string
	SampleRatio    float64
	MetricsAddress string
}

type Logging struct {
	Level         slog.Level
	Elasticsearch bool
	BulkURL       string
	Username      string
	Password      string
}

func LoadObservability(path string) (Observability, error) {
	data, err := os.ReadFile(path)
	if err != nil {
		return Observability{}, fmt.Errorf("读取网关可观测配置: %w", err)
	}
	document, err := parseYAML(string(data))
	if err != nil {
		return Observability{}, fmt.Errorf("解析网关可观测配置: %w", err)
	}
	// 与现有配置装配一致：先展开环境变量，再由 YAML 库绑定；数值先收为字符串。
	var raw struct {
		OTel struct {
			ServiceName    string `yaml:"service-name"`
			ServiceVersion string `yaml:"service-version"`
			Environment    string `yaml:"environment"`
			TracesEndpoint string `yaml:"traces-endpoint"`
			SampleRatio    string `yaml:"sample-ratio"`
			MetricsAddress string `yaml:"metrics-address"`
		} `yaml:"otel"`
		Logging struct {
			Level string `yaml:"level"`
			ES    struct {
				Enabled  string `yaml:"enabled"`
				BulkURL  string `yaml:"bulk-url"`
				Username string `yaml:"username"`
				Password string `yaml:"password"`
			} `yaml:"elasticsearch"`
		} `yaml:"logging"`
	}
	if err := bind(document, &raw); err != nil {
		return Observability{}, fmt.Errorf("装配可观测配置: %w", err)
	}
	var level slog.Level
	if err := level.UnmarshalText([]byte(raw.Logging.Level)); err != nil ||
		(raw.Logging.Level != "DEBUG" && raw.Logging.Level != "INFO" && raw.Logging.Level != "WARN" && raw.Logging.Level != "ERROR") {
		return Observability{}, fmt.Errorf("logging.level 必须是 DEBUG/INFO/WARN/ERROR")
	}
	esEnabled, err := strconv.ParseBool(raw.Logging.ES.Enabled)
	if err != nil {
		return Observability{}, fmt.Errorf("logging.elasticsearch.enabled 必须是布尔值")
	}
	ratio, err := strconv.ParseFloat(raw.OTel.SampleRatio, 64)
	if err != nil || !(ratio >= 0 && ratio <= 1) {
		return Observability{}, fmt.Errorf("otel.sample-ratio 必须介于 0 和 1")
	}
	if raw.OTel.ServiceName == "" || raw.OTel.Environment == "" {
		return Observability{}, fmt.Errorf("otel 必须指定 service-name 和 environment")
	}
	if !httpEndpoint(raw.OTel.TracesEndpoint) {
		return Observability{}, fmt.Errorf("otel.traces-endpoint 必须是完整 HTTP(S) 地址，不允许 URL 内嵌账号")
	}
	_, port, err := net.SplitHostPort(raw.OTel.MetricsAddress)
	if err != nil {
		return Observability{}, fmt.Errorf("otel.metrics-address 必须是 host:port")
	}
	if _, err := parsePort(port); err != nil {
		return Observability{}, fmt.Errorf("otel.metrics-address 端口无效")
	}
	if esEnabled && (!httpEndpoint(raw.Logging.ES.BulkURL) || !strings.HasSuffix(raw.Logging.ES.BulkURL, "/_bulk")) {
		return Observability{}, fmt.Errorf("logging.elasticsearch.bulk-url 必须是以 /_bulk 结尾的 HTTP(S) 地址")
	}
	return Observability{
		OTel: OTel{
			ServiceName: raw.OTel.ServiceName, ServiceVersion: raw.OTel.ServiceVersion, Environment: raw.OTel.Environment,
			TracesEndpoint: raw.OTel.TracesEndpoint, SampleRatio: ratio, MetricsAddress: raw.OTel.MetricsAddress,
		},
		Logging: Logging{
			Level: level, Elasticsearch: esEnabled, BulkURL: raw.Logging.ES.BulkURL,
			Username: raw.Logging.ES.Username, Password: raw.Logging.ES.Password,
		},
	}, nil
}

func httpEndpoint(value string) bool {
	u, err := url.Parse(value)
	return err == nil && (u.Scheme == "http" || u.Scheme == "https") && u.Host != "" && u.User == nil && u.RawQuery == "" && u.Fragment == ""
}
