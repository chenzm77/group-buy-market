//go:build integration

package rpc

import (
	"context"
	"os"
	"testing"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// 单独运行，避免与直连报文测试共享 Dubbo 进程级状态。只检查服务发现，不发起业务调用。
func TestNacosDubboDiscovery(t *testing.T) {
	addr, service, contract, version := os.Getenv("NACOS_SERVER_ADDR"), os.Getenv("IT_SERVICE"), os.Getenv("IT_INTERFACE"), os.Getenv("IT_VERSION")
	if addr == "" || service == "" || contract == "" || version == "" {
		t.Fatal("请提供 NACOS_SERVER_ADDR、IT_SERVICE、IT_INTERFACE 和 IT_VERSION")
	}
	registryGroup := os.Getenv("IT_REGISTRY_GROUP")
	if registryGroup == "" {
		registryGroup = "GROUP_BUY_MARKET"
	}
	client, err := New(config.Dubbo{ApplicationName: "gateway-discovery-it", RegistryGroup: registryGroup, Timeout: 3 * time.Second}, config.Nacos{
		ServerAddr: addr, Namespace: os.Getenv("NACOS_NAMESPACE"), Username: os.Getenv("NACOS_USERNAME"), Password: os.Getenv("NACOS_PASSWORD"), CacheDir: t.TempDir(), LogDir: t.TempDir(),
	})
	if err != nil {
		t.Fatal(err)
	}
	defer func() {
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		if err := client.Close(ctx); err != nil {
			t.Error(err)
		}
	}()
	backend := route.DubboBackend{InterfaceName: contract, DubboGroup: os.Getenv("IT_DUBBO_GROUP"), DubboVersion: version}
	check := func() {
		t.Helper()
		ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
		defer cancel()
		if err := client.CheckAvailable(ctx, service, backend); err != nil {
			t.Fatal(err)
		}
	}
	check()
	now := time.Now()
	client.Reconcile(nil, now)
	client.Reconcile(nil, now.Add(6*time.Minute))
	if len(client.references) != 0 {
		t.Fatal("停流引用未回收")
	}
	check()
}
