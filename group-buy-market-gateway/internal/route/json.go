package route

import (
	"bytes"
	"encoding/json"
	"fmt"
	"io"
	"reflect"
	"strings"
)

// 路由决定公网暴露和权限，缺失/null/重复字段都不能被 Go 零值悄悄掩盖。
// 这是严格解码的辅助文件，可以最后阅读；主流程只把它当作“JSON -> 结构体”的工具。
// target 是接收结果的结构体指针；required ...string 是可变参数，类比 Java String...。
func decodeObject(data []byte, target any, required ...string) (map[string]json.RawMessage, error) {
	// 第一遍按 token 检查重复键和尾部多余内容，防止普通解码把重复键覆盖掉。
	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.UseNumber()
	if err := checkJSONValue(decoder); err != nil {
		return nil, err
	}
	if _, err := decoder.Token(); err != io.EOF {
		return nil, fmt.Errorf("JSON 后面存在多余内容")
	}
	// 第二遍保留字段原文，检查必填字段有没有提供、是不是 null。
	// RawMessage 是原始 JSON 片段；这里不把所有值都变成没有类型约束的业务对象。
	var fields map[string]json.RawMessage
	if err := json.Unmarshal(data, &fields); err != nil {
		return nil, err
	}
	for _, name := range required {
		value, found := fields[name]
		if !found || bytes.Equal(bytes.TrimSpace(value), []byte("null")) {
			return nil, fmt.Errorf("JSON 必须提供非 null 的 %s", name)
		}
	}
	// encoding/json 默认也接受大小写不同的字段名；契约要求使用准确的 JSON 名称。
	allowed := make(map[string]bool)
	targetType := reflect.TypeOf(target).Elem()
	for index := 0; index < targetType.NumField(); index++ {
		name, _, _ := strings.Cut(targetType.Field(index).Tag.Get("json"), ",")
		allowed[name] = true
	}
	for name := range fields {
		if (name == "host" || name == "bucketBy" || name == "bucketName" || name == "rule") && bytes.Equal(bytes.TrimSpace(fields[name]), []byte("null")) {
			return nil, fmt.Errorf("可选字段 %s 不能为 null", name)
		}
		if !allowed[name] {
			return nil, fmt.Errorf("未知 JSON 字段: %s", name)
		}
	}
	// 最后才填充具体结构体；未知字段也拒绝，避免字段拼错后悄悄变成零值。
	decoder = json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	if err := decoder.Decode(target); err != nil {
		return nil, err
	}
	return fields, nil
}

// 消费一个完整 JSON 值；值可以是标量、对象或数组，嵌套容器递归处理。
// 只看最终 Map 找不到重复键，因此需要在解码覆盖发生前逐个读取 token。
func checkJSONValue(decoder *json.Decoder) error {
	token, err := decoder.Token()
	if err != nil {
		return err
	}
	// json.Delim 表示 {、[ 等容器边界；普通字符串、数字等标量无需往下递归。
	delimiter, isContainer := token.(json.Delim)
	if !isContainer {
		return nil
	}
	// 每次递归有自己的 keys：不同对象可以使用同名字段，同一对象不能重复。
	keys := make(map[string]bool)
	for decoder.More() {
		if delimiter == '{' {
			keyToken, err := decoder.Token()
			if err != nil {
				return err
			}
			key := keyToken.(string)
			if keys[key] {
				return fmt.Errorf("JSON 字段重复: %s", key)
			}
			keys[key] = true
		}
		if err := checkJSONValue(decoder); err != nil {
			return err
		}
	}
	// 容器内容读完后，再消费对应的 } 或 ]，把读取位置留在该值之后。
	_, err = decoder.Token()
	return err
}
