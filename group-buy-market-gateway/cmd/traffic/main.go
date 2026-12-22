// Command traffic 校验拟发布的完整 traffic 文件，默认只读。
package main

import (
	"context"
	"flag"
	"fmt"
	"os"
	"strings"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/httpapi"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/nacos"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/rpc"
)

func main() {
	if err := run(); err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
}

func run() error {
	bootstrapPath := flag.String("config", "configs/bootstrap.yaml", "网关启动配置")
	file := flag.String("file", "", "完整的候选 traffic JSON")
	expected := flag.String("publish-if", "", "填写当前 traffic 的 SHA-256 才会提交")
	probes := map[string]string{}
	flag.Func("internal", "空路由服务的服务名=Dubbo接口全名，可重复", func(arg string) error {
		name, contract, ok := strings.Cut(arg, "=")
		if !ok || name == "" || contract == "" {
			return fmt.Errorf("需要 服务名=接口全名")
		}
		probes[name] = contract
		return nil
	})
	flag.Parse()
	if *file == "" {
		return fmt.Errorf("请指定 -file")
	}
	raw, err := os.ReadFile(*file)
	if err != nil {
		return err
	}
	bootstrap, err := config.LoadBootstrap(*bootstrapPath)
	if err != nil {
		return err
	}
	source, err := nacos.NewConfigClient(bootstrap.Nacos)
	if err != nil {
		return err
	}
	defer source.Close()
	settings, err := config.Load(source, bootstrap.Imports)
	if err != nil {
		return err
	}
	if _, err := httpapi.ProjectProvider(settings.Authentication, nil); err != nil {
		return err
	}
	discovery, err := nacos.NewHTTPDiscovery(bootstrap.Nacos)
	if err != nil {
		return err
	}
	defer discovery.Close()
	upstreams, err := httpapi.NewUpstreams(settings.HTTPUpstreams, discovery)
	if err != nil {
		return err
	}
	proxy := httpapi.NewHTTPProxy(upstreams)
	defer proxy.Close()
	registry := httpapi.NewRegistry(settings.CookieSecure, nil, nil, proxy)
	var client *rpc.Client
	defer func() {
		if client != nil {
			shutdown, cancel := context.WithTimeout(context.Background(), 5*time.Second)
			defer cancel()
			client.Close(shutdown)
		}
	}()
	check := func(ctx context.Context, manifest route.Manifest) error {
		service := manifest.ServiceName
		endpoints := manifest.Routes
		if len(endpoints) == 0 {
			contract := probes[service]
			if contract == "" {
				return fmt.Errorf("空路由服务需要 -internal %s=接口全名", service)
			}
			endpoints = []route.Route{{Backend: route.Backend{Dubbo: &route.DubboBackend{InterfaceName: contract, DubboVersion: manifest.ServiceVersion}}}}
		}
		checked := make(map[[3]string]bool)
		for _, endpoint := range endpoints {
			if d := endpoint.Backend.Dubbo; d != nil {
				key := [3]string{d.InterfaceName, d.DubboGroup, d.DubboVersion}
				if checked[key] {
					continue
				}
				if settings.Dubbo.ApplicationName == "" {
					return fmt.Errorf("请先启用 Dubbo")
				}
				if client == nil {
					client, err = rpc.New(settings.Dubbo, bootstrap.Nacos)
					if err != nil {
						return err
					}
				}
				if err := client.CheckAvailable(ctx, service, *d); err != nil {
					return err
				}
				checked[key] = true
			} else {
				instances, err := upstreams.Resolve(ctx, service, manifest.ServiceVersion)
				if err != nil {
					return err
				}
				if len(instances) == 0 {
					return fmt.Errorf("无可用 HTTP 实例")
				}
			}
		}
		return nil
	}
	ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
	defer cancel()
	return validateAndPublish(ctx, source, bootstrap, string(raw), *expected, registry.ProjectCompiler(settings), check)
}

type trafficStore interface {
	Get(string) (string, error)
	CompareAndPublish(string, string, string) error
}

func validateAndPublish(ctx context.Context, store trafficStore, bootstrap config.Bootstrap, candidate, expected string,
	compile route.Compiler, check func(context.Context, route.Manifest) error) error {
	id := bootstrap.TrafficDataID
	previous, err := store.Get(id)
	if err != nil {
		return err
	}
	digest := route.TrafficDigest(previous)
	fmt.Printf("currentSha256=%s candidateSha256=%s\n", digest, route.TrafficDigest(candidate))
	if expected != "" && expected != digest {
		return fmt.Errorf("当前 traffic 与预期版本不一致")
	}
	catalog, err := store.Get(bootstrap.CatalogDataID)
	if err != nil {
		return err
	}
	manifests, err := route.Preflight(ctx, catalog, candidate, store.Get, compile)
	if err != nil {
		return err
	}
	for dataID, manifest := range manifests {
		if err := check(ctx, manifest); err != nil {
			return fmt.Errorf("%s: %w", dataID, err)
		}
	}
	if err := ctx.Err(); err != nil {
		return err
	}
	if expected == "" {
		fmt.Printf("校验通过，涉及 %d 个版本，未发布\n", len(manifests))
		return nil
	}
	// 检查期间发生目录变更时重新校验，避免使用已经退役的目标。
	latest, err := store.Get(bootstrap.CatalogDataID)
	if err != nil {
		return err
	}
	if latest != catalog {
		return fmt.Errorf("校验期间 catalog 已变化，请重新校验")
	}
	if err := store.CompareAndPublish(id, previous, candidate); err != nil {
		return err
	}
	for range 10 {
		current, err := store.Get(id)
		if err == nil && current == candidate {
			fmt.Printf("Nacos 已确认 trafficSha256=%s\n", route.TrafficDigest(candidate))
			return nil
		}
		select {
		case <-ctx.Done():
			return ctx.Err()
		case <-time.After(200 * time.Millisecond):
		}
	}
	return fmt.Errorf("提交后未能确认内容，请核对 Nacos 当前值")
}
