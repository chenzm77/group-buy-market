package auth

import "context"

// Caller 是一个请求的身份与凭证。网关各阶段直接使用字段，不依赖 RPC 的存储格式。
// UserID/Role/Phone 只能来自已认证 Session；SessionID/RefreshToken 也可能只是
// refresh/logout 待校验或待撤销的凭证，不能据此认定用户已经登录。
type Caller struct {
	UserID       int64
	Role         string
	Phone        string
	SessionID    string
	RefreshToken string
}

type callerKey struct{}

// WithCaller 在进入 RPC 时传递本请求的身份，保持 RPCInvoker 原有的 Context 接口。
// 值复制存入 Context，后续不会修改；不把 HTTP Request 或一袋无类型数据塞进 Context。
func WithCaller(ctx context.Context, caller Caller) context.Context {
	return context.WithValue(ctx, callerKey{}, caller)
}

func CallerFromContext(ctx context.Context) Caller {
	caller, _ := ctx.Value(callerKey{}).(Caller)
	return caller
}
