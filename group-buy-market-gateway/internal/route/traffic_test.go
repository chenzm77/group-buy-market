package route

import (
	"strings"
	"testing"
)

func defaultTraffic(version string) Traffic {
	return Traffic{SchemaVersion: 1, Services: map[string]ServiceTraffic{
		"group-buy-market-auth": {DefaultVersion: version},
	}}
}

func noTraffic() Traffic {
	return Traffic{SchemaVersion: 1, Services: map[string]ServiceTraffic{}}
}

func TestTrafficStrictValidation(t *testing.T) {
	valid := `{"schemaVersion":1,"services":{"group-buy-market-auth":{"defaultVersion":"1.0.0"}}}`
	traffic, err := ParseTraffic(valid)
	if err != nil || traffic.Services["group-buy-market-auth"].DefaultVersion != "1.0.0" {
		t.Fatalf("traffic=%+v error=%v", traffic, err)
	}
	for _, invalid := range []string{
		`{}`, `null`, valid + `{}`,
		strings.Replace(valid, `"schemaVersion":1`, `"schemaVersion":2`, 1),
		`{"schemaVersion":1,"services":null}`,
		`{"schemaVersion":1,"services":{"auth":null}}`,
		`{"schemaVersion":1,"services":{"auth":{}}}`,
		strings.Replace(valid, `"1.0.0"`, `null`, 1),
		strings.Replace(valid, `"1.0.0"`, `"latest"`, 1),
		strings.Replace(valid, `"1.0.0"`, `""`, 1),
		strings.Replace(valid, `group-buy-market-auth`, `../auth`, 1),
		strings.Replace(valid, `"defaultVersion":"1.0.0"`, `"defaultVersion":"1.0.0","defaultVersion":"1.1.0"`, 1),
		strings.Replace(valid, `"defaultVersion":"1.0.0"`, `"defaultVersion":"1.0.0","canary":{}`, 1),
		`{"schemaVersion":1,"services":{"auth":{"defaultVersion":"1.0.0"},"auth":{"defaultVersion":"1.1.0"}}}`,
	} {
		if _, err := ParseTraffic(invalid); err == nil {
			t.Fatalf("invalid traffic accepted: %s", invalid)
		}
	}
	if _, err := ParseTraffic(`{"schemaVersion":1,"services":{}}`); err != nil {
		t.Fatal(err)
	}
}
