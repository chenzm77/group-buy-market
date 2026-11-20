package httpapi

import (
	"encoding/json"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

const authInterface = "com.github.chenzm77.auth.api.v1_0_0.IAuthService"

func component(name, config string) route.Component {
	return route.Component{Name: name, Config: json.RawMessage(config)}
}
func authBehavior(method string) route.Behavior {
	b := route.DefaultBehavior()
	switch method {
	case "sendVerifyCode":
		b.BeforeInvoke = []route.Component{component("rate-limit.v1", `{"name":"sms","subject":"phone","algorithm":"cooldown","windowMs":60000,"limit":1}`)}
	case "login":
		b.ResponseAdapter = "issue-auth-cookies.v1"
		b.BeforeInvoke = []route.Component{component("rate-limit.v1", `{"name":"login","subject":"phone","algorithm":"sliding-window","windowMs":60000,"limit":5}`)}
	case "refresh":
		b.ResponseAdapter = "issue-auth-cookies.v1"
		b.BeforeInvoke = []route.Component{component("attach-cookie-credentials.v1", `{"required":["refreshToken"]}`)}
	case "logout":
		b.ResponseAdapter = "clear-auth-cookies.v1"
		b.BeforeInvoke = []route.Component{component("attach-cookie-credentials.v1", `{"optional":["refreshToken","sessionId"]}`)}
	case "createOrder":
		b.BeforeInvoke = []route.Component{component("rate-limit.v1", `{"name":"order-create","subject":"user","algorithm":"sliding-window","windowMs":10000,"limit":3}`)}
	}
	if method == "login" || method == "refresh" || method == "logout" {
		b.ResponsePlugins = []route.Component{component("set-response-headers.v1", `{"set":{"Cache-Control":"no-store"}}`)}
	}
	return b
}
func alipayBehavior() route.Behavior {
	b := route.DefaultBehavior()
	b.RequestAdapter = "alipay-form.v1"
	b.ResponseAdapter = "alipay-text.v1"
	b.ErrorAdapter = "alipay-error.v1"
	return b
}
