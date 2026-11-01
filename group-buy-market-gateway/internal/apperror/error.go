// Package apperror 承载 Java 服务与 Go 网关共用的错误契约，不负责 RPC 或 HTTP。
package apperror

// ErrorCategory 对应 Java 枚举的 Hessian 表达：枚举对象内的 name 才是分类名称。
// 不把 Java 枚举直接当成字符串，也不在这里绑定 HTTP 状态码。
type ErrorCategory struct {
	Name string `hessian:"name"`
}

// AppException 对应 common 中的公共异常，只接收允许对外表达的三个字段。
// Java Throwable 的堆栈、cause、detailMessage 不进入这个对外错误契约。
type AppException struct {
	Code     string         `hessian:"code"`
	Info     string         `hessian:"info"`
	Category *ErrorCategory `hessian:"category"`
}

// Error 使 *AppException 可以作为 Go error 返回；不会丢掉上面的字段。
func (e *AppException) Error() string {
	if e == nil {
		return "nil AppException"
	}
	return e.Info
}
