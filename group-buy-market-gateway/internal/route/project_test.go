package route

import (
	"encoding/json"
	"net/http/httptest"
	"strings"
	"testing"
)

func gatewayHTTP(host, path, target string) Route {
	b := DefaultBehavior()
	b.RequestAdapter, b.ResponseAdapter = "http-forward.v1", "http-forward.v1"
	return Route{Host: host, Path: path, HTTPMethod: "GET", Access: Public, Behavior: b, Backend: Backend{Type: "http", HTTP: &HTTPBackend{Path: target, Mode: "request", TimeoutMS: 500}}}
}

func TestHostPatternPriorityAndRewrite(t *testing.T) {
	router := NewRouter()
	m := authManifest(t, "1.0.0")
	m.Routes = []Route{
		gatewayHTTP("", "/rooms/{id}", "/public/{id}"),
		gatewayHTTP("live.local", "/rooms/{id}", "/r/{id}"),
		gatewayHTTP("live.local", "/rooms/top", "/top"),
		gatewayHTTP("live.local", "/rooms/{id}/messages/{seq}", "/history/{seq}/{id}"),
		gatewayHTTP("live.local", "/rooms/**", "/prefix/**"),
		gatewayHTTP("live.local", "/rooms/top/**", "/**"),
		gatewayHTTP("agent.local", "/v1/**", "/**"),
	}
	raw, _ := json.Marshal(m)
	parsed, err := ParseManifest(manifestDataID(m.ServiceName, m.ServiceVersion), string(raw))
	if err != nil {
		t.Fatal(err)
	}
	cat, ms := contracts(parsed)
	if err := router.replace(cat, ms, defaultTraffic("1.0.0")); err != nil {
		t.Fatal(err)
	}
	for path, want := range map[string]string{
		"LIVE.local:8000/rooms/top":       "/top",
		"live.local/rooms/xyz":            "/r/xyz",
		"live.local/rooms/123/messages/4": "/history/4/123",
		"live.local/rooms/123/ws":         "/prefix/123/ws",
		"live.local/rooms/top/other":      "/other",
		"live.local/rooms":                "/prefix",
		"other.local/rooms/42":            "/public/42",
		"agent.local/v1/chat/completions": "/chat/completions",
		"agent.local/v1":                  "/",
		"agent.local/v10":                 "",
		"agent.local/v1//a":               "",
		"agent.local/v1/%2e%2e/x":         "",
		"live.local/rooms/1%2Fws":         "",
	} {
		req := httptest.NewRequest("GET", "http://"+path, nil)
		sel, ok := router.MatchRequest(req)
		if !ok {
			if want != "" {
				t.Error("missing", path)
			}
			continue
		}
		result, _ := sel.Select(0)
		rewrite, err := CompileRewrite(result.Route)
		if err != nil {
			t.Fatal(err)
		}
		if got, _ := rewrite(req.URL.Path); got != want {
			t.Errorf("%s got=%s want=%s", path, got, want)
		}
	}
	m.Routes = append(m.Routes, gatewayHTTP("live.local", "/rooms/{room}", "/r/{room}"))
	cat, ms = contracts(m)
	if err := NewRouter().replace(cat, ms, defaultTraffic("1.0.0")); err == nil {
		t.Fatal("ambiguous template accepted")
	}
	for _, r := range []Route{gatewayHTTP("a:80", "/x", "/x"), gatewayHTTP("", "/a/**/b", "/a/**/b"), gatewayHTTP("", "/{id}/{id}", "/{id}"), gatewayHTTP("", "/{id}", "/b/{wrong}"), gatewayHTTP("", "/prefix/**", "/b")} {
		if r.validate() == nil {
			t.Errorf("accepted %v", r)
		}
	}
}

func TestPolicyChangesWithoutMutatingReleasedManifest(t *testing.T) {
	m := authManifest(t, "1.0.0")
	cat, ms := contracts(m)
	router := NewRouter()
	basic := defaultTraffic("1.0.0")
	if err := router.replace(cat, ms, basic); err != nil {
		t.Fatal(err)
	}
	before, _ := router.Match("POST", "/api/auth/login")
	raw := `{"schemaVersion":2,"services":{"group-buy-market-auth":{"defaultVersion":"1.0.0"}},"gatewayPolicies":[{"serviceName":"group-buy-market-auth","httpMethod":"POST","path":"/api/auth/login","rule":"login","limit":3,"windowMs":90000,"timeoutMs":428}]}`
	next, err := ParseTraffic(raw)
	if err != nil {
		t.Fatal(err)
	}
	if err := router.replace(cat, ms, next); err != nil {
		t.Fatal(err)
	}
	check := func(s VersionSelector, ms int, limit string) {
		t.Helper()
		v, _ := s.Select(0)
		if v.Route.Backend.Dubbo.TimeoutMS != ms || !strings.Contains(string(v.Route.Behavior.BeforeInvoke[0].Config), limit) {
			t.Fatalf("unexpected policy %+v", v)
		}
	}
	check(before, 0, `"limit":5`)
	after, _ := router.Match("POST", "/api/auth/login")
	check(after, 428, `"limit":3`)
	for _, bad := range []string{strings.Replace(raw, `"limit":3`, `"limit":0`, 1), strings.Replace(raw, `"login"`, `"other"`, 1), strings.Replace(raw, "/api/auth/login", "/missing", 1)} {
		if policy, err := ParseTraffic(bad); err == nil && router.replace(cat, ms, policy) == nil {
			t.Fatalf("accepted %s", bad)
		}
	}
	unchanged, _ := router.Match("POST", "/api/auth/login")
	check(unchanged, 428, `"limit":3`)
	if err := router.replace(cat, ms, basic); err != nil {
		t.Fatal(err)
	}
	reverted, _ := router.Match("POST", "/api/auth/login")
	check(reverted, 0, `"limit":5`)
}

func TestNonUserCanaryIsEntryOnly(t *testing.T) {
	a, b := authManifest(t, "1.0.0"), authManifest(t, "2.0.0")
	cat, ms := contracts(a, b)
	router := NewRouter()
	for _, tc := range []struct{ kind, name string }{
		{"ip", ""}, {"request", ""}, {"header", "X-Client"}, {"cookie", "tenant"},
	} {
		rule := &RouteCanary{BucketBy: tc.kind, BucketName: tc.name, Target: TrafficTarget{b.ServiceName, b.ServiceVersion}, UserIDs: []string{}, Percentage: 100}
		raw, _ := json.Marshal(Traffic{SchemaVersion: 2, Services: map[string]ServiceTrafficPolicy{}, RouteOverrides: []RouteOverride{
			{HTTPMethod: "POST", Path: a.Routes[0].Path, DefaultTarget: TrafficTarget{a.ServiceName, a.ServiceVersion}, Canary: rule},
		}})
		policy, err := ParseTraffic(string(raw))
		if err != nil {
			t.Fatal(err)
		}
		if err = router.replace(cat, ms, policy); err != nil {
			t.Fatal(err)
		}
		r := httptest.NewRequest("POST", a.Routes[0].Path, nil)
		s, _ := router.MatchRequest(r)
		if s.NeedsIdentity() {
			t.Fatal("unexpected login lookup")
		}
		if tc.name != "" {
			if route, _ := DispatchRequest(s, 0, r); route.ServiceVersion != "1.0.0" {
				t.Error("missing field must pick default")
			}
		}
		r.Header.Set("X-Client", "team1")
		r.Header.Set("Cookie", "tenant=team1")
		if route, _ := DispatchRequest(s, 0, r); route.ServiceVersion != "2.0.0" {
			t.Error(tc.kind)
		}
	}
}
