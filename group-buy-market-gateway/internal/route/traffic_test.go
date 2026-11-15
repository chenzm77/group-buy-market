package route

import (
	"strings"
	"testing"
)

func defaultTraffic(version string) Traffic {
	return Traffic{SchemaVersion: 1, Services: map[string]ServiceTrafficPolicy{
		"group-buy-market-auth": {DefaultVersion: version},
	}}
}

func noTraffic() Traffic {
	return Traffic{SchemaVersion: 1, Services: map[string]ServiceTrafficPolicy{}}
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

func canaryTraffic(version string, percentage int, users ...string) Traffic {
	traffic := defaultTraffic("1.0.0")
	if users == nil {
		users = []string{}
	}
	traffic.Services["group-buy-market-auth"] = ServiceTrafficPolicy{
		DefaultVersion: "1.0.0", Canary: &CanaryRule{Version: version, UserIDs: users, Percentage: percentage},
	}
	return traffic
}

func TestCanaryStrictConfigAndLargeUserIDs(t *testing.T) {
	valid := `{"schemaVersion":1,"services":{"auth":{"defaultVersion":"1.0.0","canary":{"version":"2.0.0","userIds":["9007199254740993","2"],"percentage":5}}}}`
	traffic, err := ParseTraffic(valid)
	if err != nil || traffic.Services["auth"].Canary.UserIDs[1] != "9007199254740993" {
		t.Fatalf("traffic=%+v err=%v", traffic, err)
	}
	for _, broken := range []string{
		strings.Replace(valid, `"version":"2.0.0"`, `"version":"1.0.0"`, 1),
		strings.Replace(valid, `"version":"2.0.0"`, `"version":"latest"`, 1),
		strings.Replace(valid, `"percentage":5`, `"percentage":null`, 1),
		strings.Replace(valid, `"percentage":5`, `"percentage":-1`, 1),
		strings.Replace(valid, `"percentage":5`, `"percentage":101`, 1),
		strings.Replace(valid, `"percentage":5`, `"percentage":5.5`, 1),
		strings.Replace(valid, `"percentage":5`, `"percentage":"5"`, 1),
		strings.Replace(valid, `,"percentage":5`, ``, 1),
		strings.Replace(valid, `"canary"`, `"Canary"`, 1),
		strings.Replace(valid, `"percentage":5`, `"percentage":5,"Percentage":100`, 1),
		strings.Replace(valid, `"percentage":5`, `"percentage":5,"percentage":100`, 1),
		`{"schemaVersion":1,"services":{"auth":{"defaultVersion":"1.0.0","canary":null}}}`,
	} {
		if _, err := ParseTraffic(broken); err == nil {
			t.Fatalf("bad rule accepted: %s", broken)
		}
	}
	for _, users := range []string{`null`, `[null]`, `[123]`, `[""]`, `["0"]`, `["-1"]`, `["01"]`, `["+1"]`, `[" 1"]`, `["9223372036854775808"]`, `["1","1"]`} {
		broken := strings.Replace(valid, `["9007199254740993","2"]`, users, 1)
		if _, err := ParseTraffic(broken); err == nil {
			t.Fatalf("bad user IDs accepted: %s", users)
		}
	}
}

func TestStableBucketsAndMonotonicExpansion(t *testing.T) {
	// 固定向量锁定跨网关的分桶协议，整数阈值在桶号 / 100 的下一档才命中。
	for _, vector := range []struct {
		service   string
		userID    int64
		threshold int
	}{
		{"group-buy-market-user", 1, 15},
		{"group-buy-market-user", 10001, 20},
		{"group-buy-market-order", 10001, 49},
		{"group-buy-market-user", 9007199254740993, 53},
	} {
		c := &CanaryRule{Percentage: vector.threshold - 1}
		if c.matches(vector.service, vector.userID) {
			t.Fatal("bucket changed below threshold", vector)
		}
		c.Percentage++
		if !c.matches(vector.service, vector.userID) {
			t.Fatal("bucket changed above threshold", vector)
		}
	}
	five, ten := &CanaryRule{Percentage: 5}, &CanaryRule{Percentage: 10}
	var selected int
	for id := int64(1); id <= 10000; id++ {
		if five.matches("user", id) {
			selected++
			if !ten.matches("user", id) {
				t.Fatal("expansion displaced existing user", id)
			}
		}
	}
	if selected < 400 || selected > 600 {
		t.Fatalf("unexpected 5%% distribution: %d / 10000", selected)
	}
	c := cloneCanaryRule(&CanaryRule{UserIDs: []string{"9007199254740993", "1"}})
	if !c.matches("user", 9007199254740993) || c.matches("user", 2) {
		t.Fatal("allowlist at zero percent failed")
	}
	c.Percentage = 100
	if !c.matches("user", 2) || c.matches("user", 0) || c.matches("user", -1) {
		t.Fatal("anonymous must remain on default even at 100%")
	}
}
