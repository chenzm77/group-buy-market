package auth

import (
	"context"
	"encoding/json"
	"errors"
	"strconv"
	"time"

	"github.com/redis/go-redis/v9"
)

// 键前缀与 Auth 服务的 Constants.RedisKey 一致。
const sessionPrefix = "session:"
const bannedUserPrefix = "auth:banned-user:"
const sessionTimeout = time.Second

// RedisSessionStore 是 Session 存取的包装，不创建 Redis 客户端或连接池。
// 内部持有 main 传入的共享 Client，与限流包复用同一套连接。
type RedisSessionStore struct {
	client *redis.Client
}

// NewRedisSessionStore 只保存指针，不建立连接、不执行 PING，因此不返回网络错误。
// Client 的创建、连通性检查和关闭都由 cmd/gateway 负责；本包不提供 Close，
// 避免释放 Session 包装时把限流仍在使用的共享连接也关掉。
func NewRedisSessionStore(client *redis.Client) *RedisSessionStore {
	return &RedisSessionStore{client: client}
}

func (s *RedisSessionStore) Find(ctx context.Context, sessionID string) (*Session, error) {
	ctx, cancel := context.WithTimeout(ctx, sessionTimeout)
	defer cancel()
	content, err := s.client.Get(ctx, sessionPrefix+sessionID).Bytes()
	if errors.Is(err, redis.Nil) {
		return nil, nil // Redis 的 TTL 负责 Session 到期。
	}
	if err != nil {
		return nil, err
	}
	var session Session
	if err := json.Unmarshal(content, &session); err != nil {
		// 不把包含凭证和个人信息的原始 JSON 放进错误或日志。
		return nil, errors.New("Session 不是约定的 JSON 格式")
	}
	if session.SessionID != sessionID || session.UserID <= 0 ||
		(session.Role != "USER" && session.Role != "ADMIN") {
		return nil, errors.New("Session 身份字段不完整或不匹配")
	}
	banned, err := s.client.Exists(ctx, bannedUserPrefix+strconv.FormatInt(session.UserID, 10)).Result()
	if err != nil {
		return nil, err
	}
	if banned > 0 {
		return nil, ErrAccountBanned
	}
	return &session, nil
}
