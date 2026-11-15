package main

import (
	"context"
	"strconv"
	"testing"
	"time"

	"github.com/alicebob/miniredis/v2"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/auth"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"
	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/ratelimit"
)

func TestSessionAndQuotaShareBoundedRedisClient(t *testing.T) {
	s := miniredis.RunT(t)
	port, _ := strconv.Atoi(s.Port())
	client, err := newRedisClient(context.Background(), config.Redis{Host: s.Host(), Port: port, Database: 2})
	if err != nil {
		t.Fatal(err)
	}
	defer client.Close()
	options := client.Options()
	if options.PoolSize != 32 || options.MaxActiveConns != 32 || options.MaxRetries != 0 || !options.ContextTimeoutEnabled {
		t.Fatal("Redis pool must be bounded and must not retry quota mutations")
	}
	if err := client.Set(context.Background(), "session:sid", `{"sessionId":"sid","userId":42,"role":"USER"}`, time.Minute).Err(); err != nil {
		t.Fatal(err)
	}
	session, err := auth.NewRedisSessionStore(client).Find(context.Background(), "sid")
	if err != nil || session == nil || session.UserID != 42 {
		t.Fatalf("Session lookup failed: %+v %v", session, err)
	}
	decision, err := ratelimit.NewRedisStore(client).Take(context.Background(), "quota", ratelimit.Cooldown, 1, time.Minute)
	if err != nil || !decision.Allowed || s.DB(2).TTL("quota:cooldown") != time.Minute || len(s.DB(0).Keys()) != 0 {
		t.Fatalf("quota used wrong Redis/database: decision=%+v err=%v", decision, err)
	}
}

func TestRedisPingFailureStopsInitialization(t *testing.T) {
	s := miniredis.RunT(t)
	s.SetError("unavailable")
	port, _ := strconv.Atoi(s.Port())
	client, err := newRedisClient(context.Background(), config.Redis{Host: s.Host(), Port: port})
	if err == nil || client != nil {
		t.Fatal("Redis initialization succeeded without PING")
	}
}
