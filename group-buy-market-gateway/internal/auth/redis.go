package auth

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"strconv"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"
	"github.com/redis/go-redis/v9"
)

const sessionPrefix = "session:" // 与 Auth Constants.RedisKey.SESSION_PREFIX 一致。
const sessionTimeout = time.Second

// RedisStore 共享一个有界连接池，不为每个 HTTP 请求创建 Redis 客户端。
type RedisStore struct {
	client *redis.Client
}

func NewRedisStore(ctx context.Context, settings config.Redis) (*RedisStore, error) {
	client := redis.NewClient(&redis.Options{
		Addr:     net.JoinHostPort(settings.Host, strconv.Itoa(settings.Port)),
		Password: settings.Password, DB: settings.Database, Protocol: 2,
		DialTimeout: sessionTimeout, ReadTimeout: sessionTimeout, WriteTimeout: sessionTimeout,
		PoolTimeout: sessionTimeout, PoolSize: 32, MaxActiveConns: 32,
		MaxRetries: -1, ContextTimeoutEnabled: true,
	})
	pingCtx, cancel := context.WithTimeout(ctx, sessionTimeout)
	defer cancel()
	if err := client.Ping(pingCtx).Err(); err != nil {
		_ = client.Close()
		return nil, fmt.Errorf("连接 Session Redis: %w", err)
	}
	return &RedisStore{client: client}, nil
}

func (s *RedisStore) Close() error { return s.client.Close() }

func (s *RedisStore) Find(ctx context.Context, sessionID string) (*Session, error) {
	ctx, cancel := context.WithTimeout(ctx, sessionTimeout)
	defer cancel()
	content, err := s.client.Get(ctx, sessionPrefix+sessionID).Bytes()
	if errors.Is(err, redis.Nil) {
		return nil, nil // Redis 的 TTL 已负责到期，不用自己计算 loginTime。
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
	return &session, nil
}
