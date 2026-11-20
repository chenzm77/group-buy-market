package route

import (
	"crypto/sha256"
	"encoding/binary"
	"encoding/json"
	"fmt"
	"slices"
	"strconv"
)

// Traffic 与发现目录分开：catalog 登记已发布版本，这份配置选择接收请求的版本。
// canary 可省略；现有仅含 defaultVersion 的 schema 1 配置继续有效。
type Traffic struct {
	SchemaVersion int                             `json:"schemaVersion"`
	Services      map[string]ServiceTrafficPolicy `json:"services"`
}

// ServiceTrafficPolicy 指定一个服务的默认版本和可选灰度规则。
type ServiceTrafficPolicy struct {
	DefaultVersion string      `json:"defaultVersion"`
	Canary         *CanaryRule `json:"canary,omitempty"`
}

// CanaryRule 表达一个服务的灰度目标、指定用户和已登录用户比例。
// 用户 ID 使用十进制字符串，避免 JSON 编辑器丢失 int64 精度。
type CanaryRule struct {
	Version    string   `json:"version"`
	UserIDs    []string `json:"userIds"`
	Percentage int      `json:"percentage"`
}

func (rule *CanaryRule) needsIdentity() bool {
	return rule != nil && (rule.Percentage > 0 || len(rule.UserIDs) > 0)
}

func (rule *CanaryRule) matches(serviceName string, userID int64) bool {
	if !rule.needsIdentity() || userID <= 0 {
		return false
	}
	id := strconv.FormatInt(userID, 10)
	if _, found := slices.BinarySearch(rule.UserIDs, id); found {
		return true
	}
	// 固定算法、固定输入和 10000 个桶。版本号不参与哈希，扩量不会重排原有用户。
	sum := sha256.Sum256([]byte(serviceName + "\x00" + id))
	bucket := binary.BigEndian.Uint64(sum[:8]) % 10000
	return bucket < uint64(rule.Percentage)*100
}

func cloneCanaryRule(rule *CanaryRule) *CanaryRule {
	if rule == nil {
		return nil
	}
	clonedRule := *rule
	clonedRule.UserIDs = slices.Clone(rule.UserIDs)
	slices.Sort(clonedRule.UserIDs)
	return &clonedRule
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
		var selection ServiceTrafficPolicy
		fields, err := decodeObject(raw, &selection, "defaultVersion")
		if err != nil {
			return Traffic{}, fmt.Errorf("服务 %s 的流量配置: %w", serviceName, err)
		}
		if !validServiceVersion(serviceName, selection.DefaultVersion) {
			return Traffic{}, fmt.Errorf("服务名或默认版本不合法: %s / %s", serviceName, selection.DefaultVersion)
		}
		if rawCanary, exists := fields["canary"]; exists {
			var canary CanaryRule
			if _, err := decodeObject(rawCanary, &canary, "version", "userIds", "percentage"); err != nil {
				return Traffic{}, fmt.Errorf("服务 %s 的灰度配置: %w", serviceName, err)
			}
			if !validServiceVersion(serviceName, canary.Version) || canary.Version == selection.DefaultVersion ||
				canary.Percentage < 0 || canary.Percentage > 100 {
				return Traffic{}, fmt.Errorf("服务 %s 的灰度版本必须不同于默认版本，比例必须为 0—100 的整数", serviceName)
			}
			seen := make(map[string]bool)
			for _, id := range canary.UserIDs {
				value, err := strconv.ParseInt(id, 10, 64)
				if err != nil || value <= 0 || strconv.FormatInt(value, 10) != id || seen[id] {
					return Traffic{}, fmt.Errorf("服务 %s 的灰度 userIds 必须是无重复的正 int64 十进制字符串", serviceName)
				}
				seen[id] = true
			}
			selection.Canary = cloneCanaryRule(&canary)
		}
		traffic.Services[serviceName] = selection
	}
	return traffic, nil
}
