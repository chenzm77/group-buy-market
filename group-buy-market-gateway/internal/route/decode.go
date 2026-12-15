package route

import (
	"bytes"
	"encoding/json"
	"fmt"
)

// 嵌套对象也检查必填项，避免漏写字段后被零值放行。
func (backend *Backend) UnmarshalJSON(data []byte) error {
	type wire Backend
	var decoded wire
	if _, err := decodeObject(data, &decoded, "type"); err != nil {
		return err
	}
	*backend = Backend(decoded)
	return nil
}
func (dubboBackend *DubboBackend) UnmarshalJSON(data []byte) error {
	type wire DubboBackend
	var decoded wire
	fields, err := decodeObject(data, &decoded, "interfaceName", "methodName", "parameterTypes", "dubboGroup", "dubboVersion")
	if bytes.Equal(fields["timeoutMs"], []byte("null")) {
		return fmt.Errorf("Dubbo timeoutMs 不能为 null")
	}
	if err != nil {
		return err
	}
	*dubboBackend = DubboBackend(decoded)
	return nil
}
func (httpBackend *HTTPBackend) UnmarshalJSON(data []byte) error {
	type wire HTTPBackend
	var decoded wire
	if _, err := decodeObject(data, &decoded, "path", "mode", "timeoutMs"); err != nil {
		return err
	}
	*httpBackend = HTTPBackend(decoded)
	return nil
}

func (behavior *Behavior) UnmarshalJSON(data []byte) error {
	type wire Behavior
	var decoded wire
	if _, err := decodeObject(data, &decoded, "requestAdapter", "responseAdapter", "errorAdapter", "afterAuthorize", "beforeInvoke", "response"); err != nil {
		return err
	}
	*behavior = Behavior(decoded)
	return nil
}

func (component *Component) UnmarshalJSON(data []byte) error {
	type wire Component
	var decoded wire
	if _, err := decodeObject(data, &decoded, "name", "config"); err != nil {
		return err
	}
	config := bytes.TrimSpace(decoded.Config)
	if !validText(decoded.Name) || len(config) == 0 || config[0] != '{' {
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
	decoded.Config = canonical
	*component = Component(decoded)
	return nil
}

var _ json.Unmarshaler = (*Backend)(nil)
