package httpapi

import (
	"encoding/json"
	"fmt"
	"net/http"
	"reflect"
)

// jsonResponseAdapter 成功直接输出业务数据，不增加 Result 包装。
func jsonResponseAdapter(value any) (response, error) {
	value, err := jsonValue(reflect.ValueOf(value), 0)
	if err != nil {
		return response{}, err
	}
	data, err := json.Marshal(value)
	if err != nil {
		return response{}, err
	}
	return response{status: http.StatusOK, headers: http.Header{"Content-Type": {"application/json; charset=utf-8"}}, body: data}, nil
}

func jsonErrorAdapter(failure *requestFailure) response {
	data, _ := json.Marshal(struct {
		Code string `json:"code"`
		Info string `json:"info"`
	}{Code: failure.code, Info: failure.info})
	return response{status: failure.status, headers: http.Header{"Content-Type": {"application/json; charset=utf-8"}}, body: data}
}

// Hessian 解码的 Map 可能是 map[any]any，encoding/json 不能直接编码它。
// 这里只规整容器、去掉 Java 泛化对象的 class 标记，不转换业务字段含义。
func jsonValue(value reflect.Value, depth int) (any, error) {
	if depth > 64 {
		return nil, fmt.Errorf("RPC 返回值嵌套过深")
	}
	if !value.IsValid() {
		return nil, nil
	}
	if value.Kind() == reflect.Interface || value.Kind() == reflect.Pointer {
		if value.IsNil() {
			return nil, nil
		}
		return jsonValue(value.Elem(), depth+1)
	}
	switch value.Kind() {
	case reflect.Map:
		if value.IsNil() {
			return nil, nil
		}
		result := make(map[string]any, value.Len())
		iterator := value.MapRange()
		for iterator.Next() {
			key, ok := iterator.Key().Interface().(string)
			if !ok {
				return nil, fmt.Errorf("RPC 返回的 Map 必须使用字符串键")
			}
			if key == "class" {
				continue
			}
			item, err := jsonValue(iterator.Value(), depth+1)
			if err != nil {
				return nil, err
			}
			result[key] = item
		}
		return result, nil
	case reflect.Slice, reflect.Array:
		if value.Kind() == reflect.Slice && value.IsNil() {
			return nil, nil
		}
		if bytes, ok := value.Interface().([]byte); ok {
			return bytes, nil
		}
		result := make([]any, value.Len())
		for index := range result {
			item, err := jsonValue(value.Index(index), depth+1)
			if err != nil {
				return nil, err
			}
			result[index] = item
		}
		return result, nil
	default:
		return value.Interface(), nil
	}
}
