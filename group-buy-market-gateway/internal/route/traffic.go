package route

import (
	"encoding/json"
	"fmt"
)

// Traffic 与发现目录分开：catalog 登记已发布版本，这份配置选择接收请求的版本。
// 当前只支持默认版本，不包含灰度规则或分流算法。
type Traffic struct {
	SchemaVersion int                       `json:"schemaVersion"`
	Services      map[string]ServiceTraffic `json:"services"`
}

type ServiceTraffic struct {
	DefaultVersion string `json:"defaultVersion"`
}

func ParseTraffic(content string) (Traffic, error) {
	var traffic Traffic
	fields, err := decodeObject([]byte(content), &traffic, "schemaVersion", "services")
	if err != nil {
		return Traffic{}, err
	}
	if traffic.SchemaVersion != 1 {
		return Traffic{}, fmt.Errorf("不支持的流量配置 schemaVersion: %d", traffic.SchemaVersion)
	}
	var services map[string]json.RawMessage
	if err := json.Unmarshal(fields["services"], &services); err != nil {
		return Traffic{}, err
	}
	for serviceName, raw := range services {
		var selection ServiceTraffic
		if _, err := decodeObject(raw, &selection, "defaultVersion"); err != nil {
			return Traffic{}, fmt.Errorf("服务 %s 的流量配置: %w", serviceName, err)
		}
		if !validServiceVersion(serviceName, selection.DefaultVersion) {
			return Traffic{}, fmt.Errorf("服务名或默认版本不合法: %s / %s", serviceName, selection.DefaultVersion)
		}
		traffic.Services[serviceName] = selection
	}
	return traffic, nil
}
