package httpapi

import (
	"context"
	"fmt"
	"net/url"
	"strconv"
	"strings"
)

// 静态服务在项目配置中显式声明。服务名一旦由静态表接管，缺失版本不会回退 Nacos。
type upstreams struct {
	fixed     map[string]map[string]string
	discovery HTTPResolver
}

func NewUpstreams(fixed map[string]map[string]string, discovery HTTPResolver) (HTTPResolver, error) {
	if len(fixed) == 0 {
		return discovery, nil
	}
	for name, versions := range fixed {
		if name == "" || len(versions) == 0 {
			return nil, fmt.Errorf("http-upstreams 必须声明服务名和版本")
		}
		for version, endpoint := range versions {
			u, err := url.Parse(endpoint)
			if version == "" || err != nil || u.Hostname() == "" || u.User != nil || u.Scheme != "http" && u.Scheme != "https" ||
				u.Path != "" || strings.ContainsAny(endpoint, "?#") || strings.HasSuffix(u.Host, ":") {
				return nil, fmt.Errorf("%s@%s 静态上游只接受 http(s)://主机[:端口]", name, version)
			}
			if port := u.Port(); port != "" {
				if n, err := strconv.ParseUint(port, 10, 16); err != nil || n == 0 {
					return nil, fmt.Errorf("静态上游端口无效")
				}
			}
		}
	}
	return &upstreams{fixed: fixed, discovery: discovery}, nil
}
func (u *upstreams) Prepare(service string) error {
	if u.fixed[service] != nil {
		return nil
	}
	if u.discovery == nil {
		return fmt.Errorf("服务 %s 未配置发现方式", service)
	}
	return u.discovery.Prepare(service)
}
func (u *upstreams) Resolve(ctx context.Context, service, version string) ([]string, error) {
	if versions, ok := u.fixed[service]; ok {
		endpoint, ok := versions[version]
		if !ok {
			return nil, fmt.Errorf("静态上游缺少版本 %s@%s", service, version)
		}
		return []string{endpoint}, nil
	}
	if u.discovery == nil {
		return nil, fmt.Errorf("未配置 %s 的发现方式", service)
	}
	return u.discovery.Resolve(ctx, service, version)
}
