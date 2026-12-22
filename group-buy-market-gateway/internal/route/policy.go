package route

import (
	"encoding/json"
	"fmt"
)

// GatewayPolicy 可随 Traffic 原子变更，只覆盖已发布接口的运行参数。
// 不允许添加插件、修改认证要求、目标或分桶规则。
type GatewayPolicy struct {
	ServiceName string `json:"serviceName"`
	Host        string `json:"host,omitempty"`
	HTTPMethod  string `json:"httpMethod"`
	Path        string `json:"path"`
	TimeoutMS   int    `json:"timeoutMs,omitempty"`
	Rule        string `json:"rule,omitempty"`
	Limit       int    `json:"limit,omitempty"`
	WindowMS    int    `json:"windowMs,omitempty"`
}

func (p GatewayPolicy) key() Key { return Key{p.Host, p.HTTPMethod, p.Path} }

func (p *GatewayPolicy) UnmarshalJSON(data []byte) error {
	type wire GatewayPolicy
	fields, err := decodeObject(data, (*wire)(p), "serviceName", "httpMethod", "path")
	if err != nil {
		return err
	}
	if err = p.key().validate(); err != nil {
		return err
	}
	if !serviceNamePattern.MatchString(p.ServiceName) {
		return fmt.Errorf("策略的服务名无效")
	}
	for key, value := range map[string]int{"timeoutMs": p.TimeoutMS, "limit": p.Limit, "windowMs": p.WindowMS} {
		if _, ok := fields[key]; ok && value <= 0 {
			return fmt.Errorf("策略 %s 必须大于 0", key)
		}
	}
	if p.TimeoutMS > 300000 || p.WindowMS > 86400000 {
		return fmt.Errorf("策略超时或窗口越界")
	}
	if (p.Rule != "") != (p.Limit > 0 || p.WindowMS > 0) || p.TimeoutMS == 0 && p.Rule == "" {
		return fmt.Errorf("请指定 timeoutMs 或 rule 与限流参数")
	}
	return nil
}

func policiesByService(policies []GatewayPolicy, manifests map[string]Manifest, required map[string]bool) (map[string]map[Key]GatewayPolicy, error) {
	result := map[string]map[Key]GatewayPolicy{}
	for _, p := range policies {
		rules := result[p.ServiceName]
		if rules == nil {
			rules = map[Key]GatewayPolicy{}
			result[p.ServiceName] = rules
		}
		k := p.key()
		if _, ok := rules[k]; ok {
			return nil, fmt.Errorf("重复的治理策略: %s %v", p.ServiceName, k)
		}
		found := false
		for id := range required {
			m := manifests[id]
			if m.ServiceName != p.ServiceName {
				continue
			}
			for _, r := range m.Routes {
				if r.Key() == k {
					found = true
					break
				}
			}
			if found {
				break
			}
		}
		if !found {
			return nil, fmt.Errorf("治理策略未匹配启用版本: %s %v", p.ServiceName, k)
		}
		rules[k] = p
	}
	return result, nil
}

func (p GatewayPolicy) apply(original Route) (Route, error) {
	r := CloneRoute(original)
	if p.TimeoutMS != 0 {
		if b := r.Backend.HTTP; b != nil {
			b.TimeoutMS = p.TimeoutMS
		} else {
			r.Backend.Dubbo.TimeoutMS = p.TimeoutMS
		}
	}
	if p.Rule == "" {
		return r, nil
	}
	matched := false
	for i, c := range r.Behavior.BeforeInvoke {
		if c.Name != "rate-limit.v1" {
			continue
		}
		var config map[string]json.RawMessage
		if err := json.Unmarshal(c.Config, &config); err != nil {
			return Route{}, err
		}
		var name string
		if err := json.Unmarshal(config["name"], &name); err != nil {
			return Route{}, err
		}
		if name != p.Rule {
			continue
		}
		if matched {
			return Route{}, fmt.Errorf("限流规则名称不唯一: %s", name)
		}
		matched = true
		if p.Limit != 0 {
			config["limit"], _ = json.Marshal(p.Limit)
		}
		if p.WindowMS != 0 {
			config["windowMs"], _ = json.Marshal(p.WindowMS)
		}
		data, err := json.Marshal(config)
		if err != nil {
			return Route{}, err
		}
		r.Behavior.BeforeInvoke[i].Config = data
	}
	if !matched {
		return Route{}, fmt.Errorf("%s %s 未声明限流规则 %q", r.HTTPMethod, r.Path, p.Rule)
	}
	return r, nil
}
