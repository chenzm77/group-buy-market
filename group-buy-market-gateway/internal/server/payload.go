package server

import (
	"bytes"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"mime"
	"net/http"
	"net/url"
	"reflect"
	"strings"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// JSON 和支付通知表单共用的请求体上限；不在这条通道实现文件上传。
const maxRequestBodyBytes = 1 << 20 // 1 MiB

var errJSONContentType = errors.New("请求体必须使用 application/json")
var errAlipayContentType = errors.New("支付通知请求体必须使用 application/x-www-form-urlencoded")

// requestArguments 是参数构建的唯一入口：先选 Route 专用解析，再走普通 GET/JSON 解析。
// 传入 Entry 是为了知道目标 RPC；不能仅凭 Content-Type 就让所有接口接受表单。
// 各种解析方式最终都返回同一种 Dubbo 参数列表，后续泛化调用不需要区别对待。
func requestArguments(request *http.Request, entry route.Entry) ([]any, error) {
	if isAlipayNotify(entry) {
		return alipayNotifyArguments(request, entry.Route.ParameterTypes)
	}
	parameterTypes := entry.Route.ParameterTypes
	if request.Method == http.MethodGet {
		// 不接受一部分参数在 URL、一部分参数在 Body 的歧义请求。
		if request.ContentLength != 0 || len(request.TransferEncoding) != 0 {
			return nil, fmt.Errorf("GET 参数只能放在 URL 中")
		}
		return queryArguments(request, parameterTypes)
	}
	return bodyArguments(request, parameterTypes)
}

// 按 RPC 接口和方法识别，不依赖 HTTP 路径；同一方法更换 URL 后仍使用相同解析规则。
func isAlipayNotify(entry route.Entry) bool {
	return entry.Route.InterfaceName == "com.github.chenzm77.payment.api.IPaymentService" &&
		entry.Route.MethodName == "handleAlipayNotify"
}

// alipayNotifyArguments 只负责 HTTP 表单 -> AlipayNotifyCommandDTO 的 Map 形状。
// 网关不判断支付成功、不验签；完整参数交给 Payment 的支付宝 SDK 和业务逻辑处理。
func alipayNotifyArguments(request *http.Request, parameterTypes []string) ([]any, error) {
	if request.Method != http.MethodPost {
		return nil, fmt.Errorf("支付通知只支持 POST")
	}
	if len(parameterTypes) != 1 {
		return nil, fmt.Errorf("支付通知必须使用单 DTO 参数")
	}
	if request.URL.RawQuery != "" {
		return nil, fmt.Errorf("支付通知参数只能放在表单请求体中")
	}
	mediaType, _, err := mime.ParseMediaType(request.Header.Get("Content-Type"))
	if err != nil || mediaType != "application/x-www-form-urlencoded" {
		return nil, errAlipayContentType
	}
	if request.Body == nil {
		return nil, fmt.Errorf("支付通知需要表单请求体")
	}
	body, err := io.ReadAll(http.MaxBytesReader(nil, request.Body, maxRequestBodyBytes))
	if err != nil {
		return nil, err
	}
	// ParseQuery 也能解析此格式的 Body：处理 &、=、百分号转义和 +，不合并 URL 参数。
	// 只解码一次；例如签名中的 %2B 还原为 + 后，不能再解码为一个空格。
	form, err := url.ParseQuery(string(body))
	if err != nil {
		return nil, fmt.Errorf("支付通知表单格式不正确")
	}
	if len(form) == 0 {
		return nil, fmt.Errorf("支付通知需要非空表单")
	}
	params := make(map[string]any, len(form))
	for name, values := range form {
		// DTO.params 是 Map<String, String>，不能擅自从同名多值中选择一个。
		// class 是泛化 Map 的保留类型提示；拒绝整次请求，不偷偷删字段后继续验签。
		if name == "" || name == "class" || len(values) != 1 {
			return nil, fmt.Errorf("非法支付通知字段")
		}
		// 金额、订单号、空值和未知字段一律保持字符串，不 Trim、不转数字、不筛选字段。
		params[name] = values[0]
	}
	// 外层是 DTO 的字段，内层才是支付宝参数；不是把这些参数直接当作 DTO 字段。
	return []any{map[string]any{"params": params}}, nil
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

// writeResult 成功直接输出业务数据，不新增 RPC Result 包装。
// 先完整编码再写 Header，避免编码失败时已经发出 200，无法改成错误响应。
func writeResult(w http.ResponseWriter, value any) error {
	value, err := jsonValue(reflect.ValueOf(value), 0)
	if err != nil {
		return err
	}
	data, err := json.Marshal(value)
	if err != nil {
		return err
	}
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(http.StatusOK)
	_, _ = w.Write(data)
	return nil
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

func writeError(w http.ResponseWriter, status int, code, info string) {
	data, _ := json.Marshal(struct {
		Code string `json:"code"`
		Info string `json:"info"`
	}{Code: code, Info: info})
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	_, _ = w.Write(data)
}
