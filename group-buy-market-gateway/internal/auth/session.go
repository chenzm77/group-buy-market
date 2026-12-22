// Package auth 只负责 Session 身份识别和角色准入，不处理 HTTP Cookie 输出或登录业务。
package auth

import (
	"context"
	"errors"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

// Session 是 Auth 写入 Redis 的 JSON 中，网关需要的部分。
// userId 直接解为 int64，不经过 float64，避免大整数 ID 丢失精度。
type Session = Identity

// Identity 是已验证主体。只有 Session 提供方使用 SessionID。
type Identity struct {
	SessionID string `json:"sessionId"`
	UserID    int64  `json:"userId"`
	Role      string `json:"role"`
}

// SessionStore 区分过期、账号封禁和存储故障。
type SessionStore interface {
	Find(context.Context, string) (*Session, error)
}

var (
	ErrUnauthenticated = errors.New("未登录或登录已过期")
	ErrForbidden       = errors.New("需要管理员身份")
	ErrAccountBanned   = errors.New("用户已禁用")
	ErrUnavailable     = errors.New("身份服务暂不可用")
	ErrInvalidAccess   = errors.New("未知访问要求")
)

type Authenticator struct {
	sessions SessionStore
}

func New(sessions SessionStore) *Authenticator {
	return &Authenticator{sessions: sessions}
}

// Authenticate 共用一次 Session 查询；三种策略只在“是否必须登录/管理员”上不同。
// 不缓存登录状态：每次请求都读 Redis，才能尊重 Session 到期和主动注销。
func (authenticator *Authenticator) Authenticate(ctx context.Context, access route.Access, sessionID string) (*Session, error) {
	switch access {
	case route.Public:
		return nil, nil // PUBLIC 明确不识别 Session。
	case route.OptionalLogin, route.Login, route.Admin:
	default:
		return nil, ErrInvalidAccess // 未知权限不能默认放行。
	}
	var session *Session
	if sessionID != "" {
		if authenticator == nil || authenticator.sessions == nil {
			return nil, ErrUnavailable
		}
		var err error
		session, err = authenticator.sessions.Find(ctx, sessionID)
		if errors.Is(err, ErrAccountBanned) {
			return nil, ErrAccountBanned
		}
		if err != nil {
			return nil, ErrUnavailable // Redis/编码错误不能伪装成“已过期”。
		}
		if session != nil && (session.SessionID != sessionID || session.UserID <= 0 ||
			(session.Role != "USER" && session.Role != "ADMIN")) {
			return nil, ErrUnavailable
		}
	}
	return Authorize(access, session)
}

// Authorize 根据已识别的 Session 执行选中版本的权限要求，不再次读取 Redis。
// PUBLIC 不向下游传递身份；用户被选入灰度也不意味着获得访问权限。
func Authorize(access route.Access, session *Session) (*Session, error) {
	switch access {
	case route.Public:
		return nil, nil
	case route.OptionalLogin, route.Login, route.Admin:
	default:
		return nil, ErrInvalidAccess
	}
	if session == nil {
		if access == route.OptionalLogin {
			return nil, nil // 匿名调用不携带任何用户身份字段。
		}
		return nil, ErrUnauthenticated
	}
	if access == route.Admin && session.Role != "ADMIN" {
		return nil, ErrForbidden
	}
	return session, nil
}
