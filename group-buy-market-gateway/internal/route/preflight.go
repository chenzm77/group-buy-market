package route

import (
	"context"
	"crypto/sha256"
	"fmt"
)

// 两种语言对同一份 Nacos 原文（包括空白）计算摘要，只在快照生效后记录。
func TrafficDigest(content string) string {
	return fmt.Sprintf("%x", sha256.Sum256([]byte(content)))
}

// 发布前检查和在线加载共用清单解析、执行计划编译、入口冲突检测。
// 临时 Router 只用于验证，不会替换正在使用的快照。
func Preflight(ctx context.Context, catalogJSON, trafficJSON string, get func(string) (string, error), compiler Compiler) (map[string]Manifest, error) {
	catalog, err := ParseCatalog(catalogJSON)
	if err != nil {
		return nil, err
	}
	traffic, err := ParseTraffic(trafficJSON)
	if err != nil {
		return nil, err
	}
	manifests, err := loadTargets(ctx, catalog, traffic, get)
	if err != nil {
		return nil, err
	}
	router := NewRouter()
	router.SetCompiler(compiler)
	if err := router.replace(catalog, manifests, traffic); err != nil {
		return nil, err
	}
	return manifests, nil
}

func loadTargets(ctx context.Context, catalog Catalog, traffic Traffic, get func(string) (string, error)) (map[string]Manifest, error) {
	required := traffic.requiredManifests()
	manifests := make(map[string]Manifest, len(required))
	for _, id := range catalog.DataIDs {
		if !required[id] {
			continue
		}
		if err := ctx.Err(); err != nil {
			return nil, err
		}
		raw, err := get(id)
		if err != nil {
			return nil, fmt.Errorf("读取 %s: %w", id, err)
		}
		manifest, err := ParseManifest(id, raw)
		if err != nil {
			return nil, fmt.Errorf("解析 %s: %w", id, err)
		}
		manifests[id] = manifest
		delete(required, id)
	}
	for id := range required {
		return nil, fmt.Errorf("目标版本未登记: %s", id)
	}
	return manifests, nil
}
