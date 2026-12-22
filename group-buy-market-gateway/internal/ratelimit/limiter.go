package ratelimit

import (
	"context"
	"crypto/sha256"
	"encoding/hex"
	"errors"
	"regexp"
	"strconv"
	"time"
)

var (
	ErrInvalidPhone    = errors.New("手机号格式不正确")
	ErrMissingIdentity = errors.New("此限流规则需要可信用户身份")
	ErrUnavailable     = errors.New("业务限流暂不可用")
	// 与 Auth 的 PhoneNumber 一致：只接收 11 位大陆手机号字符串，不猜测数字/国际区号。
	phonePattern = regexp.MustCompile(`^1[3-9][0-9]{9}$`)
)

// Decision 是一次准入结果。RetryAfter 仅在拒绝时有效，HTTP 表达由 httpapi 负责。
type Decision struct {
	Allowed    bool
	RetryAfter time.Duration
}

// Store 负责原子申请一个名额；没有扣除/返还接口，RPC 失败也不退还请求次数。
// key 标识“哪个业务操作 + 哪个主体”；algorithm 明确指定策略，不由 limit 推断。
type Store interface {
	Take(ctx context.Context, key string, algorithm Algorithm, limit int, window time.Duration) (Decision, error)
}

type Limiter struct {
	store     Store
	namespace string
}

func New(store Store) *Limiter {
	return NewScoped(store, "gbm")
}

func NewScoped(store Store, namespace string) *Limiter {
	return &Limiter{store: store, namespace: namespace}
}

// Allow 复用已解析的 DTO Map 和前处理确认的 userId，不读取 Body、不查询 Session。
// PUBLIC 也可能有规则：验证码和登录按请求中的手机号计数，不要求用户已登录。
func (limiter *Limiter) Allow(ctx context.Context, rule *Rule, userID int64, arguments []any) (Decision, error) {
	if rule == nil {
		return Decision{Allowed: true}, nil // 普通接口不访问 Redis，也不分摊这些额度。
	}
	if rule.Name == "" {
		return Decision{}, ErrUnavailable
	}
	var subject string
	switch rule.Subject {
	case Phone:
		if len(arguments) != 1 {
			return Decision{}, ErrInvalidPhone
		}
		fields, _ := arguments[0].(map[string]any)
		phone, _ := fields["phone"].(string)
		if !phonePattern.MatchString(phone) {
			return Decision{}, ErrInvalidPhone
		}
		subject = "phone:" + phone
	case User:
		if userID <= 0 {
			return Decision{}, ErrMissingIdentity
		}
		subject = "user:" + strconv.FormatInt(userID, 10)
	default:
		return Decision{}, ErrUnavailable // 未知主体不能静默套用用户限流。
	}
	return limiter.take(ctx, rule, subject)
}

// AllowValue 接收非身份维度。外部字段只以摘要参与计数。
func (limiter *Limiter) AllowValue(ctx context.Context, rule *Rule, value string) (Decision, error) {
	digest := sha256.Sum256([]byte(value))
	return limiter.take(ctx, rule, string(rule.Subject)+":"+hex.EncodeToString(digest[:]))
}

func (limiter *Limiter) take(ctx context.Context, rule *Rule, subject string) (Decision, error) {
	if limiter == nil || limiter.store == nil {
		return Decision{}, ErrUnavailable // 漏接依赖时，受保护操作不能默默无限放行。
	}
	key := limiter.namespace + ":gateway:ratelimit:" + rule.Name + ":" + subject
	// 这里只生成逻辑 key。RedisStore 会追加算法后缀，隔离不同算法的数据结构。
	decision, err := limiter.store.Take(ctx, key, rule.Algorithm, rule.Limit, rule.Window)
	if err != nil {
		// Redis 错误可能带命令参数，不能把 key 中的手机号直接透出或记录。
		return Decision{}, ErrUnavailable
	}
	return decision, nil
}
