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
// services 提供整服务策略，routeOverrides 为指定 HTTP 入口选择完整目标。
type Traffic struct {
	GatewayPolicies []GatewayPolicy                 `json:"gatewayPolicies,omitempty"`
	SchemaVersion   int                             `json:"schemaVersion"`
	Services        map[string]ServiceTrafficPolicy `json:"services"`
	RouteOverrides  []RouteOverride                 `json:"routeOverrides,omitempty"`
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

// TrafficTarget 精确标识一份已登记的服务版本清单。
type TrafficTarget struct {
	ServiceName    string `json:"serviceName"`
	ServiceVersion string `json:"serviceVersion"`
}

type RouteOverride struct {
	Host          string        `json:"host,omitempty"`
	HTTPMethod    string        `json:"httpMethod"`
	Path          string        `json:"path"`
	DefaultTarget TrafficTarget `json:"defaultTarget"`
	Canary        *RouteCanary  `json:"canary,omitempty"`
}

type RouteCanary struct {
	BucketBy   string        `json:"bucketBy,omitempty"`
	BucketName string        `json:"bucketName,omitempty"`
	Target     TrafficTarget `json:"target"`
	UserIDs    []string      `json:"userIds"`
	Percentage int           `json:"percentage"`
}

// 服务级分桶只接受可信用户 ID，其他分桶方式限定在公网入口。
func (rule *RouteCanary) needsIdentity() bool {
	return rule != nil && (rule.BucketBy == "" || rule.BucketBy == "user") && (rule.Percentage > 0 || len(rule.UserIDs) > 0)
}

func (rule *RouteCanary) matches(bucketKey string, userID int64) bool {
	if !rule.needsIdentity() || userID <= 0 {
		return false
	}
	id := strconv.FormatInt(userID, 10)
	if _, found := slices.BinarySearch(rule.UserIDs, id); found {
		return true
	}
	// 固定算法、固定输入和 10000 个桶。版本号不参与哈希，扩量不会重排原有用户。
	return rule.inBucket(bucketKey, id)
}

func (rule *RouteCanary) inBucket(bucketKey, id string) bool {
	sum := sha256.Sum256([]byte(bucketKey + "\x00" + id))
	bucket := binary.BigEndian.Uint64(sum[:8]) % 10000
	return bucket < uint64(rule.Percentage)*100
}

func cloneRouteCanary(rule *RouteCanary) *RouteCanary {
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
	if traffic.SchemaVersion != 1 && traffic.SchemaVersion != 2 {
		return Traffic{}, fmt.Errorf("不支持的流量配置 schemaVersion: %d", traffic.SchemaVersion)
	}
	if _, ok := fields["gatewayPolicies"]; ok && (traffic.SchemaVersion != 2 || traffic.GatewayPolicies == nil) {
		return Traffic{}, fmt.Errorf("gatewayPolicies 需要 schemaVersion 2 和数组")
	}
	if _, present := fields["routeOverrides"]; present && (traffic.SchemaVersion != 2 || traffic.RouteOverrides == nil) {
		return Traffic{}, fmt.Errorf("routeOverrides 需要 schemaVersion 2 和非 null 的数组")
	}
	seen := make(map[Key]bool)
	for _, override := range traffic.RouteOverrides {
		key := Key{override.Host, override.HTTPMethod, override.Path}
		if seen[key] {
			return Traffic{}, fmt.Errorf("入口规则重复: %s %s", key.Method, key.Path)
		}
		seen[key] = true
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
			if !validServiceVersion(serviceName, canary.Version) || canary.Version == selection.DefaultVersion {
				return Traffic{}, fmt.Errorf("服务 %s 的灰度版本无效或与默认版本相同", serviceName)
			}
			if err := validateCanaryAudience(canary.UserIDs, canary.Percentage); err != nil {
				return Traffic{}, fmt.Errorf("服务 %s: %w", serviceName, err)
			}
			selection.Canary = &canary
		}
		traffic.Services[serviceName] = selection
	}
	return traffic, nil
}

func validateCanaryAudience(userIDs []string, percentage int) error {
	if percentage < 0 || percentage > 100 {
		return fmt.Errorf("灰度比例必须在 0 到 100 之间")
	}
	slices.Sort(userIDs)
	for index, id := range userIDs {
		value, err := strconv.ParseInt(id, 10, 64)
		if err != nil || value <= 0 || strconv.FormatInt(value, 10) != id || (index > 0 && userIDs[index-1] == id) {
			return fmt.Errorf("灰度 userIds 必须是无重复的正 int64 十进制字符串")
		}
	}
	return nil
}

func (target *TrafficTarget) UnmarshalJSON(data []byte) error {
	type wire TrafficTarget
	if _, err := decodeObject(data, (*wire)(target), "serviceName", "serviceVersion"); err != nil {
		return err
	}
	if !validServiceVersion(target.ServiceName, target.ServiceVersion) {
		return fmt.Errorf("无效的路由目标 %s@%s", target.ServiceName, target.ServiceVersion)
	}
	return nil
}

func (canary *RouteCanary) UnmarshalJSON(data []byte) error {
	type wire RouteCanary
	if _, err := decodeObject(data, (*wire)(canary), "target", "userIds", "percentage"); err != nil {
		return err
	}
	switch canary.BucketBy {
	case "", "user", "ip", "request":
		if canary.BucketName != "" {
			return fmt.Errorf("此分桶方式不接受 bucketName")
		}
	case "cookie", "header":
		if !ValidFieldName(canary.BucketName) {
			return fmt.Errorf("无效的分桶字段名")
		}
	default:
		return fmt.Errorf("未知分桶方式 %s", canary.BucketBy)
	}
	if canary.BucketBy != "" && canary.BucketBy != "user" && len(canary.UserIDs) != 0 {
		return fmt.Errorf("非用户分桶不能配置 userIds")
	}
	return validateCanaryAudience(canary.UserIDs, canary.Percentage)
}

func (override *RouteOverride) UnmarshalJSON(data []byte) error {
	type wire RouteOverride
	fields, err := decodeObject(data, (*wire)(override), "httpMethod", "path", "defaultTarget")
	if err != nil {
		return err
	}
	if err := (Key{override.Host, override.HTTPMethod, override.Path}).validate(); err != nil {
		return err
	}
	if _, present := fields["canary"]; present && (override.Canary == nil || override.Canary.Target == override.DefaultTarget) {
		return fmt.Errorf("入口 %s %s 的灰度配置为空或目标与默认目标相同", override.HTTPMethod, override.Path)
	}
	return nil
}

// 路径迁移的目标可以不在 services 中。即使灰度比例是 0 也要验证候选版本。
func (traffic Traffic) requiredManifests() map[string]bool {
	required := make(map[string]bool)
	for name, policy := range traffic.Services {
		required[manifestDataID(name, policy.DefaultVersion)] = true
		if policy.Canary != nil {
			required[manifestDataID(name, policy.Canary.Version)] = true
		}
	}
	for _, override := range traffic.RouteOverrides {
		target := override.DefaultTarget
		required[manifestDataID(target.ServiceName, target.ServiceVersion)] = true
		if override.Canary != nil {
			target = override.Canary.Target
			required[manifestDataID(target.ServiceName, target.ServiceVersion)] = true
		}
	}
	return required
}
