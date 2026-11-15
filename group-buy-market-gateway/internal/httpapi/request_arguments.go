package httpapi

import (
	"bytes"
	"encoding/json"
	"fmt"
	"io"
	"mime"
	"net/http"
	"net/url"
	"strings"
)

// JSON 和支付通知表单共用的请求体上限；不在这条通道实现文件上传。
const maxRequestBodyBytes = 1 << 20 // 1 MiB

var errJSONContentType = &contentTypeError{message: "请求体必须使用 application/json"}

// requestArguments 是普通接口的参数解析：GET 平铺查询参数，其他方法 JSON 对象。
// 特殊解析由 behavior.go 装配，本函数不再判断具体业务接口。
func requestArguments(request *http.Request, parameterTypes []string) ([]any, error) {
	if request.Method == http.MethodGet {
		if request.ContentLength != 0 || len(request.TransferEncoding) != 0 {
			return nil, fmt.Errorf("GET 参数只能放在 URL 中")
		}
		return queryArguments(request, parameterTypes)
	}
	return bodyArguments(request, parameterTypes)
}

// queryArguments 实现已约定的“GET 只支持平铺参数”。
// 不猜字段类型：例如 spuId="123"，由 Java 泛化调用根据 DTO 的 Long 字段转换。
// 不先转 float64，避免号段生成的长整数在网关丢失精度。
func queryArguments(request *http.Request, parameterTypes []string) ([]any, error) {
	query, err := url.ParseQuery(request.URL.RawQuery)
	if err != nil {
		return nil, err
	}
	if len(parameterTypes) == 0 {
		if len(query) != 0 {
			return nil, fmt.Errorf("零参数接口不能携带查询参数")
		}
		return []any{}, nil
	}
	if len(parameterTypes) != 1 {
		return nil, fmt.Errorf("只支持零参数或单 DTO")
	}
	fields := make(map[string]any, len(query))
	for name, values := range query {
		// class 是 Dubbo 泛化 Map 的类型提示，不允许公网请求借它覆盖 DTO 类型。
		// 数组/嵌套参数留给 JSON 请求体；重复字段不擅自选择第一个或最后一个。
		if name == "" || name == "class" || strings.ContainsAny(name, ".[]") || len(values) != 1 {
			return nil, fmt.Errorf("非法查询字段")
		}
		fields[name] = values[0]
	}
	return []any{fields}, nil
}

// bodyArguments 不依赖任何业务 DTO：JSON 对象 -> Map，嵌套对象/数组保留原有层次。
func bodyArguments(request *http.Request, parameterTypes []string) ([]any, error) {
	if len(parameterTypes) > 1 {
		return nil, fmt.Errorf("只支持零参数或单 DTO")
	}
	if request.URL.RawQuery != "" {
		return nil, fmt.Errorf("非 GET 参数只能放在 JSON 请求体中")
	}
	var body []byte
	if request.Body != nil {
		var err error
		body, err = io.ReadAll(http.MaxBytesReader(nil, request.Body, maxRequestBodyBytes))
		if err != nil {
			return nil, err
		}
	}
	if len(bytes.TrimSpace(body)) == 0 {
		if len(parameterTypes) == 0 {
			return []any{}, nil
		}
		return nil, fmt.Errorf("单 DTO 接口需要 JSON 对象，空对象请传 {}")
	}
	mediaType, _, err := mime.ParseMediaType(request.Header.Get("Content-Type"))
	if err != nil || mediaType != "application/json" {
		return nil, errJSONContentType
	}
	decoder := json.NewDecoder(bytes.NewReader(body))
	// 默认解析到 any 会把数字变成 float64，超过 2^53 的 ID 会丢精度。
	decoder.UseNumber()
	var fields map[string]any
	if err := decoder.Decode(&fields); err != nil {
		return nil, err
	}
	if fields == nil {
		return nil, fmt.Errorf("请求体必须是 JSON 对象，不能是 null")
	}
	// Decode 只读一个 JSON 值；额外检查，拒绝 {}{} 或对象后夹带其他内容。
	if err := decoder.Decode(new(any)); err != io.EOF {
		return nil, fmt.Errorf("请求体只能包含一个 JSON 对象")
	}
	if len(parameterTypes) == 0 {
		if len(fields) != 0 {
			return nil, fmt.Errorf("零参数接口不能携带 DTO 字段")
		}
		return []any{}, nil
	}
	if _, err := normalizeArgument(fields, 0); err != nil {
		return nil, err
	}
	return []any{fields}, nil
}

// normalizeArgument 原地整理 JSON 容器，避免把 json.Number 这种 Go 专有类型交给 Hessian。
// 整数用 int64；小数和超出 int64 的数字保留原始文本，由 Java 按 DTO 字段类型转换。
// 不经 float64 中转，既保护长整数 ID，也保护 BigDecimal 金额的小数精度。
func normalizeArgument(value any, depth int) (any, error) {
	if depth > 64 {
		return nil, fmt.Errorf("请求参数嵌套过深")
	}
	switch value := value.(type) {
	case map[string]any:
		for name, item := range value {
			// 嵌套 DTO 同样不能让公网请求指定 Java 类型。
			if name == "class" {
				return nil, fmt.Errorf("请求参数不能包含 class 类型提示")
			}
			normalized, err := normalizeArgument(item, depth+1)
			if err != nil {
				return nil, err
			}
			value[name] = normalized
		}
	case []any:
		for index, item := range value {
			normalized, err := normalizeArgument(item, depth+1)
			if err != nil {
				return nil, err
			}
			value[index] = normalized
		}
	case json.Number:
		if integer, err := value.Int64(); err == nil {
			return integer, nil
		}
		return value.String(), nil
	}
	return value, nil
}
