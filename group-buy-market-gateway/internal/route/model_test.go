package route

import (
	"encoding/json"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

const authDataID = "group-buy-market-auth-gateway-api-1.0.0.json"
const catalogDataID = "group-buy-market-gateway-catalog.json"
const trafficDataID = "group-buy-market-gateway-traffic.json"

const authJSON = `{
  "schemaVersion": 3,
  "serviceName": "group-buy-market-auth",
  "serviceVersion": "1.0.0",
  "routes": [{
    "path": "/api/auth/login", "httpMethod": "POST", "access": "PUBLIC",
    "backend": {"type": "dubbo", "dubbo": {
      "interfaceName": "com.github.chenzm77.auth.api.IAuthService",
      "dubboGroup": "", "dubboVersion": "1.0.0", "methodName": "login",
      "parameterTypes": ["com.github.chenzm77.auth.api.dto.PhoneCodeAuthRequestDTO"]
    }},
    "behavior": {
      "requestAdapter": "single-dto.v1", "responseAdapter": "issue-auth-cookies.v1", "errorAdapter": "json-error.v1",
      "afterAuthorize": [],
      "beforeInvoke": [{"name": "rate-limit.v1", "config": {"name":"login","subject":"phone","algorithm":"sliding-window","windowMs":60000,"limit":5}}],
      "response": [{"name": "set-response-headers.v1", "config": {"set":{"Cache-Control":"no-store"}}}]
    }
  }]
}`

func TestOptionalLoginIsAnExplicitAccessPolicy(t *testing.T) {
	content := strings.Replace(authJSON, `"access": "PUBLIC"`, `"access": "OPTIONAL_LOGIN"`, 1)
	manifest, err := ParseManifest(authDataID, content)
	if err != nil || manifest.Routes[0].Access != OptionalLogin {
		t.Fatalf("manifest=%+v error=%v", manifest, err)
	}
}

func encode(t *testing.T, value any) string {
	t.Helper()
	data, err := json.Marshal(value)
	if err != nil {
		t.Fatal(err)
	}
	return string(data)
}

func authManifest(t *testing.T, version string) Manifest {
	t.Helper()
	manifest, err := ParseManifest(authDataID, authJSON)
	if err != nil {
		t.Fatal(err)
	}
	manifest.ServiceVersion = version
	manifest.Routes[0].Backend.Dubbo.DubboVersion = version
	return manifest
}

// 全新环境允许空发现目录和空流量配置启动，不会自动启用后来登记的服务。
func TestDeploymentCatalogAndTraffic(t *testing.T) {
	directory := filepath.Join("..", "..", "..", "deploy", "nacos", "configs", "gateway")
	data, err := os.ReadFile(filepath.Join(directory, catalogDataID))
	if err != nil {
		t.Fatal(err)
	}
	catalog, err := ParseCatalog(string(data))
	if err != nil || len(catalog.DataIDs) != 0 {
		t.Fatalf("catalog=%+v err=%v", catalog, err)
	}
	data, err = os.ReadFile(filepath.Join(directory, trafficDataID))
	if err != nil {
		t.Fatal(err)
	}
	traffic, err := ParseTraffic(string(data))
	if err != nil || len(traffic.Services) != 0 {
		t.Fatalf("traffic=%+v err=%v", traffic, err)
	}
	if err := NewRouter().replace(catalog, map[string]Manifest{}, traffic); err != nil {
		t.Fatal(err)
	}
}

func TestAuthContractAndZeroParameterRoute(t *testing.T) {
	manifest := authManifest(t, "1.0.0")
	route := manifest.Routes[0]
	if route.Access != Public || route.Backend.Dubbo.MethodName != "login" || route.Backend.Dubbo.DubboGroup != "" ||
		route.Backend.Dubbo.ParameterTypes[0] != "com.github.chenzm77.auth.api.dto.PhoneCodeAuthRequestDTO" {
		t.Fatalf("unexpected contract: %+v", route)
	}
	manifest.Routes[0].Backend.Dubbo.ParameterTypes = []string{}
	if _, err := ParseManifest(authDataID, encode(t, manifest)); err != nil {
		t.Fatalf("zero parameter route rejected: %v", err)
	}
}

func TestInvalidManifestRejected(t *testing.T) {
	for name, content := range map[string]string{
		"schema":                   strings.Replace(authJSON, `"schemaVersion": 3`, `"schemaVersion": 1`, 1),
		"schema 2 empty manifest":  `{"schemaVersion":2,"serviceName":"group-buy-market-auth","serviceVersion":"1.0.0","routes":[]}`,
		"unknown permission":       strings.Replace(authJSON, "PUBLIC", "UNKNOWN", 1),
		"missing permission":       strings.Replace(authJSON, `"access": "PUBLIC",`, "", 1),
		"null permission":          strings.Replace(authJSON, `"access": "PUBLIC"`, `"access": null`, 1),
		"duplicate permission":     strings.Replace(authJSON, `"access": "PUBLIC"`, `"access": "ADMIN", "access": "PUBLIC"`, 1),
		"missing group":            strings.Replace(authJSON, `"dubboGroup": "",`, "", 1),
		"null args":                strings.Replace(authJSON, `["com.github.chenzm77.auth.api.dto.PhoneCodeAuthRequestDTO"]`, "null", 1),
		"missing version":          strings.Replace(authJSON, `"serviceVersion": "1.0.0",`, "", 1),
		"invalid version":          strings.Replace(authJSON, `"serviceVersion": "1.0.0"`, `"serviceVersion": "latest"`, 1),
		"mismatched release field": strings.Replace(authJSON, `"serviceVersion": "1.0.0"`, `"serviceVersion": "2.0.0"`, 1),
		"empty dubbo version":      strings.Replace(authJSON, `"dubboVersion": "1.0.0"`, `"dubboVersion": ""`, 1),
		"legacy revision":          strings.Replace(authJSON, `"serviceVersion": "1.0.0"`, `"serviceVersion": "1.0.0", "releaseRevision": 1`, 1),
		"wrong service":            strings.Replace(authJSON, `"serviceName": "group-buy-market-auth"`, `"serviceName": "group-buy-market-user"`, 1),
		"trailing json":            authJSON + `{}`,
		"unknown field":            strings.Replace(authJSON, `"schemaVersion": 3`, `"extra": true, "schemaVersion": 3`, 1),
		"wildcard path":            strings.Replace(authJSON, "/api/auth/login", "/api/auth/*", 1),
		"TRACE":                    strings.Replace(authJSON, "POST", "TRACE", 1),
	} {
		t.Run(name, func(t *testing.T) {
			if _, err := ParseManifest(authDataID, content); err == nil {
				t.Fatal("invalid manifest accepted")
			}
		})
	}
	manifest := authManifest(t, "1.0.0")
	manifest.Routes = append(manifest.Routes, manifest.Routes[0])
	if _, err := ParseManifest(authDataID, encode(t, manifest)); err == nil {
		t.Fatal("duplicate route accepted")
	}
	manifest.Routes = manifest.Routes[:1]
	manifest.Routes[0].Backend.Dubbo.ParameterTypes = []string{"example.First", "example.Second"}
	if _, err := ParseManifest(authDataID, encode(t, manifest)); err == nil {
		t.Fatal("multiple RPC parameters accepted")
	}
}

func TestCatalogValidation(t *testing.T) {
	for _, content := range []string{
		`{"schemaVersion":2,"dataIds":null}`,
		`{"schemaVersion":2,"dataIds":["../secret.yaml"]}`,
		`{"schemaVersion":2,"dataIds":["auth-gateway-api-1.0.0.json","auth-gateway-api-1.0.0.json"]}`,
		`{"schemaVersion":2,"dataIds":["auth-gateway-api.json"]}`,
		`{"schemaVersion":2,"dataIds":["auth-gateway-api-latest.json"]}`,
		`{"schemaVersion":1,"dataIds":[]}`,
	} {
		if _, err := ParseCatalog(content); err == nil {
			t.Fatalf("invalid catalog accepted: %s", content)
		}
	}
	for _, version := range []string{"1.0.0", "2.1.3-rc.1", "01.2.3", "1.0.0-alpha-beta"} {
		manifest := authManifest(t, version)
		dataID := manifestDataID(manifest.ServiceName, version)
		if _, err := ParseManifest(dataID, encode(t, manifest)); err != nil {
			t.Fatal(err)
		}
		if _, err := ParseCatalog(encode(t, Catalog{SchemaVersion: 2, DataIDs: []string{dataID}})); err != nil {
			t.Fatal(err)
		}
	}
	if _, err := ParseCatalog(`{"schemaVersion":2,"dataIds":[]}`); err != nil {
		t.Fatal(err)
	}
}

func TestVersionIdentityAndLimits(t *testing.T) {
	for _, version := range []string{"", "1.0", "v1.0.0", "1.0.0+build", "1.0.0-", "1.0.0-rc..1", "1.0.0 ", "1.0.0-" + strings.Repeat("a", 59)} {
		manifest := authManifest(t, version)
		dataID := manifestDataID(manifest.ServiceName, version)
		if _, err := ParseManifest(dataID, encode(t, manifest)); err == nil {
			t.Fatalf("accepted version %q", version)
		}
	}
	manifest := authManifest(t, "1.0.0")
	manifest.ServiceName = strings.Repeat("a", 240)
	if _, err := ParseManifest(manifestDataID(manifest.ServiceName, manifest.ServiceVersion), encode(t, manifest)); err == nil {
		t.Fatal("oversize DataId accepted")
	}
	manifest = authManifest(t, "1.1.0")
	if _, err := ParseManifest(authDataID, encode(t, manifest)); err == nil {
		t.Fatal("DataId version mismatch accepted")
	}
	manifest.Routes = []Route{}
	if _, err := ParseManifest(manifestDataID(manifest.ServiceName, manifest.ServiceVersion), encode(t, manifest)); err != nil {
		t.Fatal("internal-only version rejected", err)
	}
}

func TestDubboTimeoutContract(t *testing.T) {
	for _, value := range []string{"0", "10000", "300000", "-1", "300001", "null", "1.5"} {
		raw := strings.Replace(authJSON, `"methodName":`, `"timeoutMs":`+value+`,"methodName":`, 1)
		_, err := ParseManifest(authDataID, raw)
		valid := value == "0" || value == "10000" || value == "300000"
		if (err == nil) != valid {
			t.Errorf("timeoutMs=%s: %v", value, err)
		}
	}
}
