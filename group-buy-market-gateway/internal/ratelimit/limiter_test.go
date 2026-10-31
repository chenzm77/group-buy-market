package ratelimit

import (
	"context"
	"errors"
	"reflect"
	"testing"
	"time"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/route"
)

type takeFunc func(context.Context, string, Algorithm, int, time.Duration) (Decision, error)

func (f takeFunc) Take(ctx context.Context, key string, algorithm Algorithm, limit int, window time.Duration) (Decision, error) {
	return f(ctx, key, algorithm, limit, window)
}

func businessRoute(service, method string) route.Entry {
	return route.Entry{Route: route.Route{InterfaceName: "com.github.chenzm77." + service + ".api.I" + map[string]string{"auth": "Auth", "order": "Order"}[service] + "Service", MethodName: method}}
}

func TestThreeRulesAndAliasUseCanonicalBusinessKeys(t *testing.T) {
	for _, test := range []struct {
		service, method, key string
		userID               int64
		algorithm            Algorithm
		limit                int
		window               time.Duration
	}{
		{"auth", "sendVerifyCode", "sms:phone:13800000000", 0, Cooldown, 1, time.Minute},
		{"auth", "login", "login:phone:13800000000", 0, SlidingWindow, 5, time.Minute},
		{"order", "createOrder", "order-create:user:9007199254740993", 9007199254740993, SlidingWindow, 3, 10 * time.Second},
	} {
		t.Run(test.method, func(t *testing.T) {
			calls := 0
			l := New(takeFunc(func(_ context.Context, key string, algorithm Algorithm, limit int, window time.Duration) (Decision, error) {
				calls++
				if key != "gbm:gateway:ratelimit:"+test.key || algorithm != test.algorithm || limit != test.limit || window != test.window {
					t.Fatalf("key=%q algorithm=%s limit=%d window=%s", key, algorithm, limit, window)
				}
				return Decision{Allowed: true}, nil
			}))
			entry := businessRoute(test.service, test.method)
			fields := map[string]any{"phone": "13800000000", "userId": int64(666)}
			for _, alias := range []string{"/api/original", "/api/alias"} {
				entry.Route.Path = alias
				decision, err := l.Allow(context.Background(), entry, test.userID, []any{fields})
				if err != nil || !decision.Allowed {
					t.Fatalf("decision=%+v err=%v", decision, err)
				}
			}
			if calls != 2 || !reflect.DeepEqual(fields, map[string]any{"phone": "13800000000", "userId": int64(666)}) {
				t.Fatal("incorrect calls or mutated RPC arguments")
			}
		})
	}
}

func TestInvalidSubjectNeverUsesRedis(t *testing.T) {
	l := New(takeFunc(func(context.Context, string, Algorithm, int, time.Duration) (Decision, error) {
		t.Fatal("invalid subject used Redis")
		return Decision{}, nil
	}))
	for _, args := range [][]any{
		nil, {nil}, {map[string]any{}}, {map[string]any{"phone": int64(13800000000)}},
		{map[string]any{"phone": "1380000000"}}, {map[string]any{"phone": " 13800000000"}},
		{map[string]any{"phone": "+8613800000000"}}, {map[string]any{"phone": "12800000000"}},
		{map[string]any{"phone": "13800000000"}, nil},
	} {
		if _, err := l.Allow(context.Background(), businessRoute("auth", "login"), 0, args); !errors.Is(err, ErrInvalidPhone) {
			t.Fatalf("args=%v error=%v", args, err)
		}
	}
	for _, id := range []int64{0, -1} {
		if _, err := l.Allow(context.Background(), businessRoute("order", "createOrder"), id, []any{map[string]any{"userId": int64(42)}}); !errors.Is(err, ErrMissingIdentity) {
			t.Fatalf("untrusted identity accepted: %v", err)
		}
	}
}

func TestUnmatchedRoutesSkipRedisAndMissingDependenciesFailClosed(t *testing.T) {
	var absent *Limiter
	for _, entry := range []route.Entry{businessRoute("auth", "refresh"), businessRoute("auth", "logout"), businessRoute("order", "cancelOrder"), {}} {
		if decision, err := absent.Allow(context.Background(), entry, 0, nil); err != nil || !decision.Allowed {
			t.Fatalf("unmatched route=%v decision=%+v err=%v", entry, decision, err)
		}
	}
	for _, l := range []*Limiter{nil, New(nil), New(takeFunc(func(context.Context, string, Algorithm, int, time.Duration) (Decision, error) {
		return Decision{}, errors.New("SECRET command with phone")
	}))} {
		if _, err := l.Allow(context.Background(), businessRoute("auth", "sendVerifyCode"), 0, []any{map[string]any{"phone": "13800000000"}}); err != ErrUnavailable {
			t.Fatalf("expected safe unavailable error, got %v", err)
		}
	}
}
