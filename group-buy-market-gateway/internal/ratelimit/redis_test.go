package ratelimit

import (
	"context"
	"fmt"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"github.com/alicebob/miniredis/v2"
	"github.com/redis/go-redis/v9"
)

// 测试启动进程内 Redis 协议服务，实际执行嵌入的 Lua，不需要外部 Redis 容器。
func testStore(t *testing.T, address string) *RedisStore {
	t.Helper()
	client := redis.NewClient(&redis.Options{Addr: address, Protocol: 2, MaxRetries: -1, ContextTimeoutEnabled: true})
	t.Cleanup(func() { _ = client.Close() })
	return NewRedisStore(client)
}

func requireTake(t *testing.T, store *RedisStore, key string, algorithm Algorithm, limit int, window time.Duration, allowed bool, wait time.Duration) {
	t.Helper()
	decision, err := store.Take(context.Background(), key, algorithm, limit, window)
	if err != nil || decision.Allowed != allowed || decision.RetryAfter != wait {
		t.Fatalf("decision=%+v error=%v; want allowed=%v wait=%s", decision, err, allowed, wait)
	}
}

func TestCooldownDoesNotRenewWhenRejectedAndRecoversAtBoundary(t *testing.T) {
	s := miniredis.RunT(t)
	store := testStore(t, s.Addr())
	requireTake(t, store, "sms:phone1", Cooldown, 1, time.Minute, true, 0)
	requireTake(t, store, "sms:phone1", Cooldown, 1, time.Minute, false, time.Minute)
	requireTake(t, store, "sms:phone2", Cooldown, 1, time.Minute, true, 0)
	s.FastForward(time.Minute - time.Millisecond)
	requireTake(t, store, "sms:phone1", Cooldown, 1, time.Minute, false, time.Millisecond)
	if s.TTL("sms:phone1:cooldown") != time.Millisecond {
		t.Fatal("rejection renewed cooldown")
	}
	s.FastForward(time.Millisecond)
	if s.Exists("sms:phone1:cooldown") {
		t.Fatal("expired key was not cleaned up")
	}
	requireTake(t, store, "sms:phone1", Cooldown, 1, time.Minute, true, 0)
}

func TestSlidingWindowExpiresIndividualRequestsNotWholeFixedWindows(t *testing.T) {
	s := miniredis.RunT(t)
	store := testStore(t, s.Addr())
	now := time.Unix(1700000000, 0)
	s.SetTime(now)
	advance := func(d time.Duration) {
		now = now.Add(d)
		s.SetTime(now)
		s.FastForward(d)
	}
	// 在第 0、1、2 秒分别申请，不能在整十秒切换时把三个名额全部重置。
	requireTake(t, store, "order:user1", SlidingWindow, 3, 10*time.Second, true, 0)
	advance(time.Second)
	requireTake(t, store, "order:user1", SlidingWindow, 3, 10*time.Second, true, 0)
	advance(time.Second)
	requireTake(t, store, "order:user1", SlidingWindow, 3, 10*time.Second, true, 0)
	advance(8*time.Second - time.Millisecond)
	before := s.TTL("order:user1:sliding-window")
	requireTake(t, store, "order:user1", SlidingWindow, 3, 10*time.Second, false, time.Millisecond)
	if s.TTL("order:user1:sliding-window") != before {
		t.Fatal("rejection renewed sliding-window TTL")
	}
	advance(time.Millisecond)
	requireTake(t, store, "order:user1", SlidingWindow, 3, 10*time.Second, true, 0)
	requireTake(t, store, "order:user1", SlidingWindow, 3, 10*time.Second, false, time.Second)
	advance(10 * time.Second)
	if s.Exists("order:user1:sliding-window") {
		t.Fatal("idle sliding-window key was not cleaned up")
	}
	requireTake(t, store, "order:user1", SlidingWindow, 3, 10*time.Second, true, 0)
}

func TestConcurrentGatewaysShareQuotaEvenInSameMillisecond(t *testing.T) {
	for _, test := range []struct {
		algorithm Algorithm
		limit     int
	}{{Cooldown, 1}, {SlidingWindow, 1}, {SlidingWindow, 3}, {SlidingWindow, 5}} {
		t.Run(fmt.Sprintf("%s-%d", test.algorithm, test.limit), func(t *testing.T) {
			s := miniredis.RunT(t)
			s.SetTime(time.Unix(1700000000, 0))
			stores := []*RedisStore{testStore(t, s.Addr()), testStore(t, s.Addr())}
			var accepted atomic.Int32
			var workers sync.WaitGroup
			for i := 0; i < 40; i++ {
				workers.Go(func() {
					decision, err := stores[i%2].Take(context.Background(), "same-subject", test.algorithm, test.limit, time.Minute)
					if err != nil {
						t.Errorf("Take error: %v", err)
					} else if decision.Allowed {
						accepted.Add(1)
					}
				})
			}
			workers.Wait()
			if accepted.Load() != int32(test.limit) {
				t.Fatalf("accepted=%d want=%d", accepted.Load(), test.limit)
			}
			if test.algorithm == SlidingWindow {
				count, err := stores[0].client.ZCard(context.Background(), "same-subject:sliding-window").Result()
				if err != nil || count != int64(test.limit) {
					t.Fatalf("same-millisecond records overwritten or rejection counted: count=%d err=%v", count, err)
				}
			}
		})
	}
}

func TestLuaReloadAndRedisFailures(t *testing.T) {
	s := miniredis.RunT(t)
	store := testStore(t, s.Addr())
	ctx := context.Background()
	requireTake(t, store, "login", SlidingWindow, 5, time.Minute, true, 0)
	if err := store.client.ScriptFlush(ctx).Err(); err != nil {
		t.Fatal(err)
	}
	requireTake(t, store, "login", SlidingWindow, 5, time.Minute, true, 0)
	if count := store.client.ZCard(ctx, "login:sliding-window").Val(); count != 2 {
		t.Fatalf("script cache fallback consumed extra quota: %d", count)
	}
	if err := s.Set("bad-window:sliding-window", "wrong Redis type"); err != nil {
		t.Fatal(err)
	}
	if _, err := store.Take(ctx, "bad-window", SlidingWindow, 5, time.Minute); err == nil {
		t.Fatal("wrong type did not fail closed")
	}
	if err := s.Set("bad-cooldown:cooldown", "no expiry"); err != nil {
		t.Fatal(err)
	}
	if _, err := store.Take(ctx, "bad-cooldown", Cooldown, 1, time.Minute); err == nil {
		t.Fatal("non-expiring cooldown did not fail closed")
	}
	canceled, cancel := context.WithCancel(ctx)
	cancel()
	if _, err := store.Take(canceled, "canceled", Cooldown, 1, time.Minute); err == nil || s.Exists("canceled:cooldown") {
		t.Fatal("canceled request was accepted")
	}
	s.SetError("Redis unavailable")
	if _, err := store.Take(ctx, "failure", SlidingWindow, 3, time.Minute); err == nil {
		t.Fatal("Redis outage was accepted")
	}
}

func TestExplicitAlgorithmsHaveSeparateRedisTypesAndQuotas(t *testing.T) {
	s := miniredis.RunT(t)
	s.SetTime(time.Unix(1700000000, 0))
	store := testStore(t, s.Addr())
	// 同一个业务 key 下，显式选择不同算法就使用独立存储，不做历史额度迁移。
	requireTake(t, store, "operation:subject", Cooldown, 1, time.Minute, true, 0)
	requireTake(t, store, "operation:subject", SlidingWindow, 1, time.Minute, true, 0)
	requireTake(t, store, "operation:subject", Cooldown, 1, time.Minute, false, time.Minute)
	requireTake(t, store, "operation:subject", SlidingWindow, 1, time.Minute, false, time.Minute)
	ctx := context.Background()
	for key, want := range map[string]string{
		"operation:subject:cooldown":       "string",
		"operation:subject:sliding-window": "zset",
	} {
		if kind, err := store.client.Type(ctx, key).Result(); err != nil || kind != want {
			t.Fatalf("key=%s type=%s want=%s err=%v", key, kind, want, err)
		}
	}
	// 滑动窗口从 1 次调成 2 次，沿用已有那一条记录，不换算法、不清空历史。
	requireTake(t, store, "operation:subject", SlidingWindow, 2, time.Minute, true, 0)
	requireTake(t, store, "operation:subject", SlidingWindow, 2, time.Minute, false, time.Minute)
}

func TestInvalidAlgorithmsAndCooldownLimitsDoNotWriteRedis(t *testing.T) {
	s := miniredis.RunT(t)
	store := testStore(t, s.Addr())
	for _, test := range []struct {
		algorithm Algorithm
		limit     int
		window    time.Duration
	}{
		{"", 1, time.Minute}, {"typo", 5, time.Minute},
		{Cooldown, 2, time.Minute}, {Cooldown, 0, time.Minute},
		{SlidingWindow, -1, time.Minute}, {SlidingWindow, 1, time.Microsecond},
	} {
		decision, err := store.Take(context.Background(), "invalid", test.algorithm, test.limit, test.window)
		if err == nil || decision.Allowed || len(s.Keys()) != 0 {
			t.Fatalf("invalid policy=%+v decision=%+v err=%v keys=%v", test, decision, err, s.Keys())
		}
	}
}

func TestLegacyKeyIsNotReusedOrDeleted(t *testing.T) {
	s := miniredis.RunT(t)
	store := testStore(t, s.Addr())
	if err := s.Set("old-operation", "1"); err != nil {
		t.Fatal(err)
	}
	s.SetTTL("old-operation", time.Minute)
	// 旧版留下 String，新版滑动窗口用带算法后缀的 ZSET，不报 WRONGTYPE。
	// 这是一次新额度，不伪装成对旧额度的无损迁移。
	requireTake(t, store, "old-operation", SlidingWindow, 3, time.Minute, true, 0)
	if value, err := s.Get("old-operation"); err != nil || value != "1" || s.TTL("old-operation") != time.Minute {
		t.Fatalf("legacy data was modified: value=%s err=%v", value, err)
	}
}
