package rpc

import (
	"context"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"runtime"
	"syscall"
	"testing"
	"time"

	"dubbo.apache.org/dubbo-go/v3/client"
	"dubbo.apache.org/dubbo-go/v3/common/extension"
	"dubbo.apache.org/dubbo-go/v3/filter/generic"
	"dubbo.apache.org/dubbo-go/v3/global"
	"dubbo.apache.org/dubbo-go/v3/graceful_shutdown"
	getty "github.com/apache/dubbo-getty"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/httpapi"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/ratelimit"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
	logger "github.com/dubbogo/gost/log/logger"
	"github.com/redis/go-redis/v9"
)

type fixedEndpoint string

func (f fixedEndpoint) Prepare(string) error { return nil }
func (f fixedEndpoint) Resolve(context.Context, string, string) ([]string, error) {
	return []string{string(f)}, nil
}

func TestRunLocalBenchmark(t *testing.T) {
	dir := os.Getenv("BENCH_CONTROL")
	if dir == "" {
		t.Skip()
	}
	slog.SetDefault(slog.New(slog.NewTextHandler(io.Discard, &slog.HandlerOptions{Level: slog.LevelWarn})))
	rdb := redis.NewClient(&redis.Options{Addr: os.Getenv("BENCH_REDIS"), Protocol: 2, MaxRetries: -1, ContextTimeoutEnabled: true})
	defer rdb.Close()
	for i := 1; i <= 100; i++ {
		sid := fmt.Sprintf("bench%d", i)
		raw := fmt.Sprintf(`{"sessionId":"%s","userId":%d,"role":"USER"}`, sid, i)
		if err := rdb.Set(context.Background(), "session:"+sid, raw, time.Hour).Err(); err != nil {
			t.Fatal(err)
		}
	}
	sdk, err := client.NewClient(client.SetClientApplication(&global.ApplicationConfig{Name: "benchmark"}),
		client.WithClientProtocolDubbo(), client.WithClientNoCheck(), client.WithClientClusterFailFast(),
		client.WithClientRetries(0), client.WithClientLoadBalanceRandom(), client.WithClientRequestTimeout(3*time.Second),
		client.WithClientShutdown(graceful_shutdown.WithoutInternalSignal()))
	if err != nil {
		t.Fatal(err)
	}
	logger.SetLoggerLevel("error")
	if e := getty.SetLoggerLevel(getty.LoggerLevelError); e != nil {
		t.Fatal(e)
	}
	defer extension.GetProtocol("dubbo").Destroy()
	port, err := os.ReadFile(filepath.Join(dir, "port"))
	if err != nil {
		t.Fatal(err)
	}
	c := newClient(3*time.Second, func(key referenceKey) (*generic.GenericService, error) {
		return sdk.NewGenericService(key.InterfaceName, client.WithURL("dubbo://127.0.0.1:"+string(port)), client.WithVersion(key.Version))
	})
	proxy := httpapi.NewHTTPProxy(fixedEndpoint(os.Getenv("BENCH_UPSTREAM")))
	defer proxy.Close()
	registry := httpapi.NewRegistry(false, ratelimit.New(ratelimit.NewRedisStore(rdb)), c, proxy)
	router := route.NewRouter()
	router.SetCompiler(registry.Compile)
	var routes []route.Route
	names := []string{"proxy", "auth", "limit", "echo", "snapshot", "throttle"}
	if os.Getenv("EXTRA") == "1" {
		names = append(names, "pooled")
	}
	for _, name := range names {
		b := route.DefaultBehavior()
		access := route.Public
		var backend route.Backend
		if name == "echo" || name == "snapshot" {
			backend = route.Backend{Type: "dubbo", Dubbo: &route.DubboBackend{InterfaceName: "com.github.chenzm77.goods.infrastructure.cache.GoodsProbe", MethodName: name, ParameterTypes: []string{"com.github.chenzm77.goods.api.dto.ProductDetailRequestDTO"}, DubboVersion: "1.0.0", TimeoutMS: 3000}}
		} else {
			b.RequestAdapter = "http-forward.v1"
			b.ResponseAdapter = "http-forward.v1"
			backend = route.Backend{Type: "http", HTTP: &route.HTTPBackend{Path: "/upstream", Mode: "request", TimeoutMS: 3000}}
			if name != "proxy" && name != "pooled" {
				access = route.Login
			}
			if name == "limit" || name == "throttle" {
				limit := 100000
				if name == "throttle" {
					limit = 10
				}
				b.BeforeInvoke = []route.Component{{Name: "rate-limit.v1", Config: []byte(fmt.Sprintf(`{"name":"%s","subject":"user","algorithm":"sliding-window","windowMs":1000,"limit":%d}`, name, limit))}}
			}
		}
		routes = append(routes, route.Route{HTTPMethod: "GET", Path: "/api/" + name, Access: access, Backend: backend, Behavior: b})
	}
	if err := router.LoadBench(routes); err != nil {
		t.Fatal(err)
	}
	h := httpapi.NewGatewayRoutingHandler(router, auth.New(auth.NewRedisSessionStore(rdb)))
	server := httptest.NewServer(h)
	defer server.Close()
	stats := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		var usage syscall.Rusage
		if err := syscall.Getrusage(syscall.RUSAGE_SELF, &usage); err != nil {
			panic(err)
		}
		var m runtime.MemStats
		runtime.ReadMemStats(&m)
		fmt.Fprintln(w, usage.Utime.Nano()+usage.Stime.Nano(), m.TotalAlloc, m.NumGC, m.HeapAlloc)
	}))
	defer stats.Close()
	if err := os.WriteFile(filepath.Join(dir, "addr"), []byte(server.URL+" "+stats.URL), 0600); err != nil {
		t.Fatal(err)
	}
	for end := time.Now().Add(8 * time.Minute); time.Now().Before(end); time.Sleep(100 * time.Millisecond) {
		if _, err := os.Stat(filepath.Join(dir, "stopgo")); err == nil {
			return
		}
	}
	t.Fatal("timeout")
}
