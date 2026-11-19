package rpc

import (
	"context"
	"strconv"
	"strings"

	"dubbo.apache.org/dubbo-go/v3/common/constant"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
)

// requestAttachments 合并追踪字段、已验证身份与路由声明的原始凭证。
func requestAttachments(ctx context.Context, session *auth.Session, cookieSessionID, refreshToken string) map[string]any {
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
	sessionID := cookieSessionID
	if session != nil {
		sessionID = session.SessionID
		attachments["x-gbm-user-id"] = strconv.FormatInt(session.UserID, 10)
		attachments["x-gbm-role"] = session.Role
		if session.Phone != "" {
			attachments["x-gbm-phone"] = session.Phone
		}
	}
	if sessionID != "" {
		attachments["x-gbm-session-id"] = sessionID
	}
	if refreshToken != "" {
		attachments["x-gbm-refresh-token"] = refreshToken
	}
	return attachments
}
