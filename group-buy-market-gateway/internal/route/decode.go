package route

import (
	"bytes"
	"encoding/json"
	"fmt"
)

// 嵌套对象也检查必填项，避免漏写字段后被零值放行。
func (b *Backend) UnmarshalJSON(data []byte) error {
	type wire Backend
	var v wire
	if _, err := decodeObject(data, &v, "type"); err != nil {
		return err
	}
	*b = Backend(v)
	return nil
}
func (b *DubboBackend) UnmarshalJSON(data []byte) error {
	type wire DubboBackend
	var v wire
	if _, err := decodeObject(data, &v, "interfaceName", "methodName", "parameterTypes", "dubboGroup", "dubboVersion"); err != nil {
		return err
	}
	*b = DubboBackend(v)
	return nil
}
func (b *HTTPBackend) UnmarshalJSON(data []byte) error {
	type wire HTTPBackend
	var v wire
	if _, err := decodeObject(data, &v, "path", "mode", "timeoutMs"); err != nil {
		return err
	}
	*b = HTTPBackend(v)
	return nil
}

func (b *Behavior) UnmarshalJSON(data []byte) error {
	type wire Behavior
	var v wire
	if _, err := decodeObject(data, &v, "requestAdapter", "responseAdapter", "errorAdapter", "afterAuthorize", "beforeInvoke", "response"); err != nil {
		return err
	}
	*b = Behavior(v)
	return nil
}

func (b *Component) UnmarshalJSON(data []byte) error {
	type wire Component
	var v wire
	if _, err := decodeObject(data, &v, "name", "config"); err != nil {
		return err
	}
	config := bytes.TrimSpace(v.Config)
	if !validText(v.Name) || len(config) == 0 || config[0] != '{' {
		return fmt.Errorf("组件名称和 config 对象必须有效")
	}
	// 配置具体字段由组件工厂检查，此处保留精确的 JSON 数值。
	var value any
	decoder := json.NewDecoder(bytes.NewReader(config))
	decoder.UseNumber()
	if err := decoder.Decode(&value); err != nil {
		return err
	}
	canonical, err := json.Marshal(value)
	if err != nil {
		return err
	}
	v.Config = canonical
	*b = Component(v)
	return nil
}

var _ json.Unmarshaler = (*Backend)(nil)
