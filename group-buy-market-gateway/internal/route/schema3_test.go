package route

import (
	"encoding/json"
	"os"
	"strings"
	"testing"
)

func TestSharedSchema3ContractsRoundTrip(t *testing.T) {
	for _, tc := range []struct{ file, id string }{
		{"schema3-auth.json", "group-buy-market-auth-gateway-api-1.0.0.json"},
		{"schema3-http.json", "demo-http-gateway-api-2.0.0.json"},
	} {
		t.Run(tc.file, func(t *testing.T) {
			raw, err := os.ReadFile("../../testdata/contracts/" + tc.file)
			if err != nil {
				t.Fatal(err)
			}
			manifest, err := ParseManifest(tc.id, string(raw))
			if err != nil {
				t.Fatal(err)
			}
			encoded, err := json.Marshal(manifest)
			if err != nil {
				t.Fatal(err)
			}
			if _, err = ParseManifest(tc.id, string(encoded)); err != nil {
				t.Fatal("canonical round trip", err)
			}
		})
	}
}
func TestSchema3RejectsAmbiguousNestedContracts(t *testing.T) {
	raw, err := os.ReadFile("../../testdata/contracts/schema3-auth.json")
	if err != nil {
		t.Fatal(err)
	}
	for _, tc := range []struct{ old, new string }{
		{`"dubboGroup": "resolved-group",`, ``},
		{`"parameterTypes": []`, `"parameterTypes": null`},
		{`"requestAdapter": "single-dto.v1"`, `"RequestAdapter": "single-dto.v1"`},
		{`"behavior": {`, `"behavior": {"access": [],`},
		{`"afterAuthorize": [],`, `"afterAuthorize": null,`},
		{`"afterAuthorize": [],`, ``},
		{`"type": "dubbo"`, `"type": "dubbo", "type": "http"`},
	} {
		changed := strings.Replace(string(raw), tc.old, tc.new, 1)
		if changed == string(raw) {
			t.Fatal("fixture no longer contains", tc.old)
		}
		if _, err = ParseManifest("group-buy-market-auth-gateway-api-1.0.0.json", changed); err == nil {
			t.Fatalf("accepted %s", tc.new)
		}
	}
}

func TestComponentRequiresConfigObject(t *testing.T) {
	var c Component
	if err := json.Unmarshal([]byte(`{"name":"set-response-headers.v1","config":[]}`), &c); err == nil {
		t.Fatal("accepted array as plugin config")
	}
}

func TestSchema3RequiresBeforeInvokeList(t *testing.T) {
	for _, field := range []string{"", `"beforeInvoke":null,`} {
		raw := `{"requestAdapter":"single-dto.v1","responseAdapter":"json.v1","errorAdapter":"json-error.v1","afterAuthorize":[],` + field + `"response":[]}`
		var behavior Behavior
		if err := json.Unmarshal([]byte(raw), &behavior); err == nil {
			t.Fatalf("accepted missing or null beforeInvoke: %s", raw)
		}
	}
}
func TestHTTPContractRejectsInstanceCoordinates(t *testing.T) {
	raw, err := os.ReadFile("../../testdata/contracts/schema3-http.json")
	if err != nil {
		t.Fatal(err)
	}
	for _, extra := range []string{`"endpoints":["http://localhost:8081"]`, `"nacos":{"serviceName":"other"}`} {
		changed := strings.Replace(string(raw), `"http": {`, `"http": {`+extra+",", 1)
		if _, err := ParseManifest("demo-http-gateway-api-2.0.0.json", changed); err == nil {
			t.Fatalf("route accepted instance coordinates: %s", extra)
		}
	}
}
