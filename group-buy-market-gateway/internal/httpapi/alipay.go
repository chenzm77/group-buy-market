package httpapi

import (
	"errors"
	"fmt"
	"io"
	"mime"
	"net/http"
	"net/url"
	"reflect"
)

var errAlipayContentType = &contentTypeError{message: "支付通知请求体必须使用 application/x-www-form-urlencoded"}

// alipayFormRequestAdapter 只负责 HTTP 表单 -> AlipayNotifyCommandDTO 的 Map 形状。
// 网关不判断支付成功、不验签；完整参数交给 Payment 的支付宝 SDK 和业务逻辑处理。
func alipayFormRequestAdapter(request *http.Request, parameterTypes []string) ([]any, error) {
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

// 支付通知只接受后端明确返回的 success；未知值不能被包装成确认成功。
func alipayTextResponseAdapter(value any) (response, error) {
	result, err := jsonValue(reflect.ValueOf(value), 0)
	if err != nil || result != "success" {
		return response{}, errors.New("支付通知没有返回约定的成功确认")
	}
	return alipayReply(http.StatusOK, "success"), nil
}

func alipayErrorAdapter(failure *requestFailure) response {
	return alipayReply(failure.status, "failure")
}

func alipayReply(status int, text string) response {
	return response{
		status:  status,
		headers: http.Header{"Content-Type": {"text/plain; charset=utf-8"}, "Cache-Control": {"no-store"}},
		body:    []byte(text), // 不加 JSON 引号、换行或其他包装。
	}
}
