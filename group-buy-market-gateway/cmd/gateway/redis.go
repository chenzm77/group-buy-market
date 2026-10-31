package main

import (
	"context"
	"fmt"
	"net"
	"strconv"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"
	"github.com/redis/go-redis/v9"
)

// Redis 的连接生命周期属于组装入口，不属于某个业务包。
// Session 只读和限流写入共用连接池；不自动重试，避免超时后重复消耗限流名额。
func newRedisClient(ctx context.Context, settings config.Redis) (*redis.Client, error) {
	client := redis.NewClient(&redis.Options{
		Addr:     net.JoinHostPort(settings.Host, strconv.Itoa(settings.Port)),
		Password: settings.Password, DB: settings.Database, Protocol: 2,
		DialTimeout: time.Second, ReadTimeout: time.Second, WriteTimeout: time.Second,
		PoolTimeout: time.Second, PoolSize: 32, MaxActiveConns: 32,
		MaxRetries: -1, ContextTimeoutEnabled: true,
	})
	pingCtx, cancel := context.WithTimeout(ctx, time.Second)
	defer cancel()
	if err := client.Ping(pingCtx).Err(); err != nil {
		_ = client.Close()
		return nil, fmt.Errorf("连接网关 Redis: %w", err)
	}
	return client, nil
}
