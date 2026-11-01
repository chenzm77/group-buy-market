package rpc

import (
	hessian "github.com/apache/dubbo-go-hessian2"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/apperror"
)

func init() {
	// 类型注册是进程级的，必须在第一次解码响应之前完成。
	// 只对齐公共异常契约；普通业务 DTO 仍走泛化 Map，不逐个注册。
	hessian.RegisterPOJOMapping("com.github.chenzm77.common.enums.ErrorCategory", &apperror.ErrorCategory{})
	hessian.RegisterPOJOMapping("com.github.chenzm77.common.exception.AppException", &apperror.AppException{})
	// 不嵌入 Hessian 的 Throwable，也不实现其 GetStackTrace：当前 Dubbo-go 会先将
	// Throwabler 收拢为只有类名/消息的 GenericException。这里只实现 Go error，
	// 解码后 SDK 的 expt.(error) 分支才能原样保留 *AppException 及其业务字段。
}
