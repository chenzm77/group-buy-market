package rpc

import (
	"context"
	"strconv"
	"strings"

	"dubbo.apache.org/dubbo-go/v3/common/constant"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
)

// callerAttachments 是身份数据 -> Dubbo attachment 的唯一适配入口。
// HTTP 和限流只认识 auth.Caller；每个请求到这里才生成 SDK 所需的字符串字段。
// 清除父 Context 中的旧身份，保留追踪等其他信息，不修改原 Map。
func callerAttachments(ctx context.Context) map[string]any {
	caller := auth.CallerFromContext(ctx)
	attachments := make(map[string]any)
	copyUntrusted := func(key string, value any) {
		if !strings.HasPrefix(strings.ToLower(key), "x-gbm-") {
			attachments[key] = value
		}
	}
	switch existing := ctx.Value(constant.AttachmentKey).(type) {
	case map[string]any:
		for key, value := range existing {
			copyUntrusted(key, value)
		}
	case map[string]string:
		for key, value := range existing {
			copyUntrusted(key, value)
		}
	}
	if caller.UserID > 0 {
		attachments["x-gbm-user-id"] = strconv.FormatInt(caller.UserID, 10)
		attachments["x-gbm-role"] = caller.Role
		if caller.Phone != "" {
			attachments["x-gbm-phone"] = caller.Phone
		}
	}
	if caller.SessionID != "" {
		attachments["x-gbm-session-id"] = caller.SessionID
	}
	if caller.RefreshToken != "" {
		attachments["x-gbm-refresh-token"] = caller.RefreshToken
	}
	return attachments
}
