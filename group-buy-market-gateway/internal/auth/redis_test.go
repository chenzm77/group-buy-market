package auth

import (
	"context"
	"errors"
	"strings"
	"testing"
	"time"

	"github.com/redis/go-redis/v9"
)

// 使用真实客户端的命令 Hook 替代网络，只测试 GET 坐标、期限和 JSON 解码。
type readHook struct {
	t       *testing.T
	content string
	err     error
}

func (h readHook) DialHook(next redis.DialHook) redis.DialHook { return next }
func (h readHook) ProcessPipelineHook(next redis.ProcessPipelineHook) redis.ProcessPipelineHook {
	return next
}
func (h readHook) ProcessHook(_ redis.ProcessHook) redis.ProcessHook {
	return func(ctx context.Context, cmd redis.Cmder) error {
		if cmd.Name() != "get" || cmd.Args()[1] != "session:test-session" {
			h.t.Fatalf("unexpected Redis command: %v", cmd.Args())
		}
		deadline, ok := ctx.Deadline()
		if !ok || time.Until(deadline) > sessionTimeout {
			h.t.Fatal("Session GET has no bounded deadline")
		}
		cmd.(*redis.StringCmd).SetVal(h.content)
		cmd.SetErr(h.err)
		return h.err
	}
}

func TestRedisSessionContract(t *testing.T) {
	for _, test := range []struct {
		name, content string
		redisErr      error
		missing, bad  bool
	}{
		{"java-json", `{"sessionId":"test-session","userId":9007199254740993,"publicUserId":"U001","phone":"13800000000","nickname":"测试","avatar":null,"role":"ADMIN","loginTime":1700000000}`, nil, false, false},
		{"expired", "", redis.Nil, true, false},
		{"outage", "", errors.New("Redis unavailable"), false, true},
		{"old-binary", "\x01\x02kryo", nil, false, true},
		{"null", "null", nil, false, true},
		{"empty", `{}`, nil, false, true},
		{"missing-role", `{"sessionId":"test-session","userId":1}`, nil, false, true},
		{"wrong-key", `{"sessionId":"another","userId":1,"role":"USER"}`, nil, false, true},
		{"bad-role", `{"sessionId":"test-session","userId":1,"role":"ROOT"}`, nil, false, true},
		{"overflow", `{"sessionId":"test-session","userId":9223372036854775808,"role":"USER"}`, nil, false, true},
	} {
		t.Run(test.name, func(t *testing.T) {
			client := redis.NewClient(&redis.Options{})
			defer client.Close()
			client.AddHook(readHook{t, test.content, test.redisErr})
			store := NewRedisSessionStore(client)
			if store.client != client {
				t.Fatal("Session store must reuse the provided Redis client")
			}
			session, err := store.Find(context.Background(), "test-session")
			if (err != nil) != test.bad || (session == nil && err == nil) != test.missing {
				t.Fatalf("session=%+v error=%v", session, err)
			}
			if !test.bad && !test.missing && (session.UserID != 9007199254740993 || session.Role != "ADMIN") {
				t.Fatalf("lost identity or integer precision: %+v", session)
			}
			if err != nil && strings.Contains(err.Error(), "test-session") {
				t.Fatal("error exposes Session content")
			}
		})
	}
}
