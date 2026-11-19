package config

import (
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

type memorySource map[string]string

func (s memorySource) Get(dataID string) (string, error) {
	content, exists := s[dataID]
	if !exists {
		return "", fmt.Errorf("配置不存在")
	}
	return content, nil
}

func TestLoadRepositoryBootstrapAndNacosFiles(t *testing.T) {
	t.Setenv("NACOS_SERVER_ADDR", "nacos:8848")
	t.Setenv("NACOS_NAMESPACE", "group-buy-market-dev")
	t.Setenv("NACOS_GROUP", "GROUP_BUY_MARKET")
	t.Setenv("NACOS_HTTP_GROUP", "TEST_HTTP")
	t.Setenv("NACOS_USERNAME", "gateway")
	t.Setenv("NACOS_PASSWORD", "secret")
	t.Setenv("REDIS_HOST", "redis")
	t.Setenv("REDIS_PORT", "6379")
	t.Setenv("REDIS_DATABASE", "2")
	password := "123: # not yaml\nother: secret ${NOT_AN_ENV_REFERENCE}"
	t.Setenv("REDIS_PASSWORD", password)
	t.Setenv("GATEWAY_LISTEN_ADDRESS", "0.0.0.0:8081")
	t.Setenv("NACOS_DUBBO_GROUP", "GROUP_BUY_MARKET")
	t.Setenv("GATEWAY_RPC_TIMEOUT", "2s")
	t.Setenv("GATEWAY_COOKIE_SECURE", "true")
	bootstrap, err := LoadBootstrap(filepath.Join("..", "..", "configs", "bootstrap.yaml"))
	if err != nil {
		t.Fatal(err)
	}
	if bootstrap.Nacos.ServerAddr != "nacos:8848" || bootstrap.Nacos.Namespace != "group-buy-market-dev" ||
		bootstrap.Nacos.HTTPRegistryGroup != "TEST_HTTP" || bootstrap.Nacos.Group != "GROUP_BUY_MARKET" || bootstrap.CatalogDataID != "group-buy-market-gateway-catalog.json" ||
		bootstrap.TrafficDataID != "group-buy-market-gateway-traffic.json" {
		t.Fatalf("bootstrap coordinates incorrect: %+v", bootstrap)
	}
	if len(bootstrap.Imports) != 1 || bootstrap.Imports[0] != "group-buy-market-gateway.yaml" {
		t.Fatalf("gateway must only import its own main config: %v", bootstrap.Imports)
	}
	data, err := os.ReadFile(filepath.Join("..", "..", "..", "deploy", "nacos", "configs", "services", "group-buy-market-gateway.yaml"))
	if err != nil {
		t.Fatal(err)
	}
	// 内存源只提供网关主配置，保证启动不再需要公共 Spring Redis 文件。
	files := memorySource{"group-buy-market-gateway.yaml": string(data)}
	settings, err := Load(files, bootstrap.Imports)
	if err != nil {
		t.Fatal(err)
	}
	if settings.ListenAddress != "0.0.0.0:8081" || settings.Redis.Host != "redis" || settings.Redis.Port != 6379 ||
		settings.Redis.Database != 2 || settings.Redis.Password != password || !settings.CookieSecure {
		t.Fatal("repository configuration was not mapped correctly")
	}
	if settings.Dubbo.ApplicationName != "group-buy-market-gateway" || settings.Dubbo.RegistryGroup != "GROUP_BUY_MARKET" || settings.Dubbo.Timeout != 2*time.Second {
		t.Fatalf("Dubbo 配置装配失败: %+v", settings.Dubbo)
	}
}

func TestBootstrapRequiresSeparateRoutingConfigIDs(t *testing.T) {
	base := "nacos:\n  server-addr: localhost:8848\n  group: TEST\nimports: [gateway.yaml]\n"
	for _, ids := range []string{
		"gateway-catalog-data-id: catalog.json\n",
		"gateway-traffic-data-id: traffic.json\n",
		"gateway-catalog-data-id: same.json\ngateway-traffic-data-id: same.json\n",
		"gateway-catalog-data-id: catalog.json\ngateway-traffic-data-id: ' traffic.json '\n",
	} {
		path := filepath.Join(t.TempDir(), "bootstrap.yaml")
		if err := os.WriteFile(path, []byte(base+ids), 0600); err != nil {
			t.Fatal(err)
		}
		if _, err := LoadBootstrap(path); err == nil {
			t.Fatalf("invalid routing config IDs accepted: %s", ids)
		}
	}
}

const baseConfig = `server:
  listen-address: 127.0.0.1:8080
redis:
  host: redis
  port: 6379
  database: 0
  password: original
dubbo:
  application-name: gateway
  registry-group: GROUP_BUY_MARKET
  timeout: 3s
`

func TestImportsMergeInOrder(t *testing.T) {
	files := memorySource{
		"common.yaml":    baseConfig,
		"gateway.yaml":   "server:\n  listen-address: 0.0.0.0:9090\n",
		"extension.yaml": "redis:\n  database: 3\n  password: \"\"\n",
	}
	settings, err := Load(files, []string{"common.yaml", "gateway.yaml", "extension.yaml"})
	if err != nil {
		t.Fatal(err)
	}
	if settings.ListenAddress != "0.0.0.0:9090" || settings.Redis.Host != "redis" ||
		settings.Redis.Port != 6379 || settings.Redis.Database != 3 || settings.Redis.Password != "" {
		t.Fatalf("deep merge failed: %+v", settings)
	}
}

func TestConfigErrorsDoNotFallBackToSilentDefaults(t *testing.T) {
	for name, content := range map[string]string{
		"empty":                "",
		"malformed":            "server: [",
		"multiple documents":   baseConfig + "---\nserver: other\n",
		"duplicate keys":       baseConfig + "server: duplicate\n",
		"bad port":             strings.Replace(baseConfig, "port: 6379", "port: 70000", 1),
		"missing required env": strings.Replace(baseConfig, "host: redis", "host: ${GBM_GATEWAY_TEST_MISSING_ENV}", 1),
		"bad rpc timeout":      strings.Replace(baseConfig, "timeout: 3s", "timeout: -1s", 1),
		"bad cookie policy":    strings.Replace(baseConfig, "listen-address: 127.0.0.1:8080", "listen-address: 127.0.0.1:8080\n  cookie-secure: sometimes", 1),
	} {
		t.Run(name, func(t *testing.T) {
			if _, err := Load(memorySource{"test.yaml": content}, []string{"test.yaml"}); err == nil {
				t.Fatal("invalid configuration accepted")
			}
		})
	}
	if _, err := Load(memorySource{}, []string{"missing.yaml"}); err == nil {
		t.Fatal("missing remote configuration accepted")
	}
}

func TestEnvironmentPlaceholders(t *testing.T) {
	t.Setenv("GBM_TEST_PRESENT", "actual")
	t.Setenv("GBM_TEST_EMPTY", "")
	for _, test := range []struct{ input, expected string }{
		{"${GBM_TEST_PRESENT:default}", "actual"},
		{"${GBM_TEST_EMPTY:default}", ""},
		{"${GBM_TEST_UNSET:}", ""},
		{"${GBM_TEST_UNSET:${GBM_TEST_PRESENT:default}}", "actual"},
		{"url=${GBM_TEST_UNSET:http://nacos:8848}/x", "url=http://nacos:8848/x"},
		{"${GBM_TEST_PRESENT}-${GBM_TEST_UNSET:tail}", "actual-tail"},
	} {
		actual, err := expandEnv(test.input)
		if err != nil || actual != test.expected {
			t.Fatalf("expand %q = %q, %v", test.input, actual, err)
		}
	}
	for _, invalid := range []string{"${GBM_TEST_UNSET}", "${GBM_TEST_UNSET", "${:default}"} {
		if _, err := expandEnv(invalid); err == nil {
			t.Fatalf("invalid placeholder accepted: %s", invalid)
		}
	}
}
