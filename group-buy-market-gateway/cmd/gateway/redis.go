package main

import (
	"context"
	"fmt"
	"net"
	"strconv"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"
	"github.com/redis/go-redis/extra/redisotel/v9"
	"github.com/redis/go-redis/v9"
)

// Redis 的连接生命周期属于组装入口，不属于某个业务包。
// Session 只读和限流写入共用连接池；不自动重试，避免超时后重复消耗限流名额。
func newRedisClient(ctx context.Context, settings config.Redis) (*redis.Client, error) {
	client := redis.NewClient(&redis.Options{
		Addr:                  net.JoinHostPort(settings.Host, strconv.Itoa(settings.Port)),
		Password:              settings.Password,
		DB:                    settings.Database,
		Protocol:              2,
		DialTimeout:           time.Second,
		ReadTimeout:           time.Second,
		WriteTimeout:          time.Second,
		PoolTimeout:           time.Second,
		PoolSize:              32,
		MaxActiveConns:        32,
		MaxRetries:            -1,
		ContextTimeoutEnabled: true,
	})
	// Hook 基于每次命令的 ctx 创建子 Span。禁止采集命令文本：key/参数可能含 Session 或手机号。
	if err := redisotel.InstrumentTracing(client, redisotel.WithDBStatement(false)); err != nil {
		_ = client.Close()
		return nil, fmt.Errorf("初始化 Redis Trace: %w", err)
	}
	if err := redisotel.InstrumentMetrics(client); err != nil {
		_ = client.Close()
		return nil, fmt.Errorf("初始化 Redis Metrics: %w", err)
	}
	pingCtx, cancel := context.WithTimeout(ctx, time.Second)
	defer cancel()
	if err := client.Ping(pingCtx).Err(); err != nil {
		_ = client.Close()
		return nil, fmt.Errorf("连接网关 Redis: %w", err)
	}
	return client, nil
}
