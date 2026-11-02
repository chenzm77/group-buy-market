package server

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"reflect"
)

// response 是已经准备好的 HTTP 响应，不是发给客户端的 JSON 包装。
// 状态、头、Body 全部准备成功后才统一写回，避免半套 Cookie 或提前发出 200。
type response struct {
	status  int
	headers http.Header
	body    []byte
}

// writeResponse 是整个网关主链路唯一接触 ResponseWriter 的写回函数。
// 参数解析、鉴权、限流、RPC 分类及特殊接口适配都不直接提交响应。
func writeResponse(w http.ResponseWriter, result response) {
	for name, values := range result.headers {
		w.Header()[name] = append([]string(nil), values...)
	}
	w.WriteHeader(result.status)
	if len(result.body) != 0 {
		_, _ = w.Write(result.body)
	}
}

// reject 为所有阶段共用的失败出口：接口决定格式，阶段只补充 Retry-After 等信息。
func (b routeBehavior) reject(ctx context.Context, failure *requestFailure) *response {
	if failure == nil || ctx.Err() != nil {
		return nil
	}
	result := b.failure(failure)
	if result.headers == nil {
		result.headers = make(http.Header)
	}
	for name, values := range failure.headers {
		result.headers[name] = append([]string(nil), values...)
	}
	return &result
}

// jsonResponse 成功直接输出业务数据，不增加 Result 包装。
func jsonResponse(value any) (response, error) {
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

func jsonFailureResponse(failure *requestFailure) response {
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
