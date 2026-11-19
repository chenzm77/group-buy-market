package route

import "encoding/json"

// 旧 schema 2 唯一的兼容入口；schema 3 不再根据业务接口名猜测处理方式。
func decodeLegacyRoute(data []byte) (Route, error) {
	var old struct {
		Path           string   `json:"path"`
		HTTPMethod     string   `json:"httpMethod"`
		Access         Access   `json:"access"`
		InterfaceName  string   `json:"interfaceName"`
		DubboGroup     string   `json:"dubboGroup"`
		DubboVersion   string   `json:"dubboVersion"`
		MethodName     string   `json:"methodName"`
		ParameterTypes []string `json:"parameterTypes"`
	}
	_, err := decodeObject(data, &old, "path", "httpMethod", "access", "interfaceName", "dubboGroup", "dubboVersion", "methodName", "parameterTypes")
	if err != nil {
		return Route{}, err
	}
	r := Route{Path: old.Path, HTTPMethod: old.HTTPMethod, Access: old.Access, Backend: Backend{Type: "dubbo", Dubbo: &DubboBackend{old.InterfaceName, old.MethodName, old.ParameterTypes, old.DubboGroup, old.DubboVersion}}, Behavior: DefaultBehavior()}
	c := func(name, config string) Component { return Component{Name: name, Config: json.RawMessage(config)} }
	if old.InterfaceName == "com.github.chenzm77.auth.api.IAuthService" {
		switch old.MethodName {
		case "sendVerifyCode":
			r.Behavior.BeforeInvoke = append(r.Behavior.BeforeInvoke, c("rate-limit.v1", `{"name":"sms","subject":"phone","algorithm":"cooldown","windowMs":60000,"limit":1}`))
		case "login":
			r.Behavior.ResponseAdapter = "auth-cookies.v1"
			r.Behavior.BeforeInvoke = append(r.Behavior.BeforeInvoke, c("rate-limit.v1", `{"name":"login","subject":"phone","algorithm":"sliding-window","windowMs":60000,"limit":5}`))
		case "refresh":
			r.Behavior.ResponseAdapter = "auth-cookies.v1"
			r.Behavior.Access = append(r.Behavior.Access, c("refresh-credential.v1", `{}`))
		case "logout":
			r.Behavior.ResponseAdapter = "logout-cookies.v1"
			r.Behavior.Access = append(r.Behavior.Access, c("logout-credentials.v1", `{}`))
		}
		if old.MethodName == "login" || old.MethodName == "refresh" || old.MethodName == "logout" {
			r.Behavior.Response = append(r.Behavior.Response, c("response-headers.v1", `{"set":{"Cache-Control":"no-store"}}`))
		}
	}
	if old.InterfaceName == "com.github.chenzm77.order.api.IOrderService" && old.MethodName == "createOrder" {
		r.Behavior.BeforeInvoke = append(r.Behavior.BeforeInvoke, c("rate-limit.v1", `{"name":"order-create","subject":"user","algorithm":"sliding-window","windowMs":10000,"limit":3}`))
	}
	if old.InterfaceName == "com.github.chenzm77.payment.api.IPaymentService" && old.MethodName == "handleAlipayNotify" {
		r.Behavior.RequestAdapter = "alipay-form.v1"
		r.Behavior.ResponseAdapter = "alipay-text.v1"
		r.Behavior.ErrorAdapter = "alipay-error.v1"
	}
	return r, nil
}
