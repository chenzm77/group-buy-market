package route

import (
	"encoding/json"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

const authDataID = "group-buy-market-auth-gateway-api.json"
const catalogDataID = "group-buy-market-gateway-catalog.json"

const authJSON = `{
  "schemaVersion": 1,
  "serviceName": "group-buy-market-auth",
  "releaseRevision": 1,
  "routes": [{
    "path": "/api/auth/login", "httpMethod": "POST", "access": "PUBLIC",
    "interfaceName": "com.github.chenzm77.auth.api.IAuthService",
    "dubboGroup": "", "dubboVersion": "1.0.0", "methodName": "login",
    "parameterTypes": ["com.github.chenzm77.auth.api.dto.PhoneCodeAuthRequestDTO"]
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

func authManifest(t *testing.T, revision int64) Manifest {
	t.Helper()
	manifest, err := ParseManifest(authDataID, authJSON)
	if err != nil {
		t.Fatal(err)
	}
	manifest.ReleaseRevision = revision
	return manifest
}

func TestActualDeploymentCatalogAndPlaceholders(t *testing.T) {
	directory := filepath.Join("..", "..", "..", "deploy", "nacos", "configs", "gateway")
	data, err := os.ReadFile(filepath.Join(directory, catalogDataID))
	if err != nil {
		t.Fatal(err)
	}
	catalog, err := ParseCatalog(string(data))
	if err != nil || len(catalog.DataIDs) != 12 {
		t.Fatalf("catalog: %+v, %v", catalog, err)
	}
	for _, dataID := range catalog.DataIDs {
		data, err := os.ReadFile(filepath.Join(directory, dataID))
		if err != nil {
			t.Fatal(err)
		}
		manifest, err := ParseManifest(dataID, string(data))
		if err != nil || manifest.ReleaseRevision != 0 || len(manifest.Routes) != 0 {
			t.Fatalf("placeholder %s: %+v, %v", dataID, manifest, err)
		}
	}
}

func TestAuthContractAndZeroParameterRoute(t *testing.T) {
	manifest := authManifest(t, 1)
	route := manifest.Routes[0]
	if route.Access != Public || route.MethodName != "login" || route.DubboGroup != "" ||
		route.ParameterTypes[0] != "com.github.chenzm77.auth.api.dto.PhoneCodeAuthRequestDTO" {
		t.Fatalf("unexpected contract: %+v", route)
	}
	manifest.Routes[0].ParameterTypes = []string{}
	if _, err := ParseManifest(authDataID, encode(t, manifest)); err != nil {
		t.Fatalf("zero parameter route rejected: %v", err)
	}
}

func TestInvalidManifestRejected(t *testing.T) {
	for name, content := range map[string]string{
		"schema":                    strings.Replace(authJSON, `"schemaVersion": 1`, `"schemaVersion": 2`, 1),
		"unknown permission":        strings.Replace(authJSON, "PUBLIC", "UNKNOWN", 1),
		"missing permission":        strings.Replace(authJSON, `"access": "PUBLIC",`, "", 1),
		"null permission":           strings.Replace(authJSON, `"access": "PUBLIC"`, `"access": null`, 1),
		"duplicate permission":      strings.Replace(authJSON, `"access": "PUBLIC"`, `"access": "ADMIN", "access": "PUBLIC"`, 1),
		"missing group":             strings.Replace(authJSON, `"dubboGroup": "",`, "", 1),
		"null args":                 strings.Replace(authJSON, `["com.github.chenzm77.auth.api.dto.PhoneCodeAuthRequestDTO"]`, "null", 1),
		"missing revision":          strings.Replace(authJSON, `"releaseRevision": 1,`, "", 1),
		"zero revision with routes": strings.Replace(authJSON, `"releaseRevision": 1`, `"releaseRevision": 0`, 1),
		"wrong service":             strings.Replace(authJSON, `"serviceName": "group-buy-market-auth"`, `"serviceName": "group-buy-market-user"`, 1),
		"trailing json":             authJSON + `{}`,
		"unknown field":             strings.Replace(authJSON, `"schemaVersion": 1`, `"extra": true, "schemaVersion": 1`, 1),
		"wildcard path":             strings.Replace(authJSON, "/api/auth/login", "/api/auth/*", 1),
		"OPTIONS":                   strings.Replace(authJSON, "POST", "OPTIONS", 1),
	} {
		t.Run(name, func(t *testing.T) {
			if _, err := ParseManifest(authDataID, content); err == nil {
				t.Fatal("invalid manifest accepted")
			}
		})
	}
	manifest := authManifest(t, 1)
	manifest.Routes = append(manifest.Routes, manifest.Routes[0])
	if _, err := ParseManifest(authDataID, encode(t, manifest)); err == nil {
		t.Fatal("duplicate route accepted")
	}
	manifest.Routes = manifest.Routes[:1]
	manifest.Routes[0].ParameterTypes = []string{"example.First", "example.Second"}
	if _, err := ParseManifest(authDataID, encode(t, manifest)); err == nil {
		t.Fatal("multiple RPC parameters accepted")
	}
}

func TestCatalogValidation(t *testing.T) {
	for _, content := range []string{
		`{"schemaVersion":1,"dataIds":null}`,
		`{"schemaVersion":1,"dataIds":["../secret.yaml"]}`,
		`{"schemaVersion":1,"dataIds":["auth-gateway-api.json","auth-gateway-api.json"]}`,
		`{"schemaVersion":2,"dataIds":[]}`,
	} {
		if _, err := ParseCatalog(content); err == nil {
			t.Fatalf("invalid catalog accepted: %s", content)
		}
	}
	if _, err := ParseCatalog(`{"schemaVersion":1,"dataIds":[]}`); err != nil {
		t.Fatalf("explicit empty catalog must be allowed: %v", err)
	}
}
