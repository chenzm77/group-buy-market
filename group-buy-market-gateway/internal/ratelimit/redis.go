package ratelimit

import (
	"context"
	"crypto/rand"
	_ "embed"
	"errors"
	"time"

	"github.com/redis/go-redis/v9"
)

// go:embed 在编译时把脚本包含到二进制中，部署无需额外挂载 Lua 文件。
//
//go:embed cooldown.lua
var cooldownLua string

//go:embed sliding_window.lua
var slidingWindowLua string

var (
	cooldownScript = redis.NewScript(cooldownLua)
	windowScript   = redis.NewScript(slidingWindowLua)
)

const redisTimeout = time.Second

type RedisStore struct {
	client *redis.Client
}

// 客户端由 main 创建并关闭，Session 和限流复用同一个有界连接池。
func NewRedisStore(client *redis.Client) *RedisStore {
	return &RedisStore{client: client}
}

// Take 的主线：检查规则 → 按算法选择脚本 → 原子申请名额 → 解析准入结果。
// 调用方已经决定策略，本层只负责执行，不根据次数猜测业务意图。
func (s *RedisStore) Take(ctx context.Context, key string, algorithm Algorithm, limit int, window time.Duration) (Decision, error) {
	if s == nil || s.client == nil || limit <= 0 || window.Milliseconds() <= 0 {
		return Decision{}, ErrUnavailable
	}
	windowMS := window.Milliseconds() // Lua 与 Redis 的 PX/PTTL 都使用毫秒。
	var script *redis.Script
	var args []any
	switch algorithm {
	case Cooldown:
		// 这是冷却策略的参数检查，不是通过 limit == 1 自动选择算法。
		if limit != 1 {
			return Decision{}, errors.New("冷却策略的 limit 必须为 1")
		}
		script = cooldownScript
		args = []any{windowMS} // 对应 cooldown.lua 的 ARGV[1]。
	case SlidingWindow:
		script = windowScript
		// 三个参数依次是窗口、次数上限、本次请求的唯一标识。
		// 即使 limit 为 1 也照常执行滑动窗口；唯一标识避免同毫秒请求互相覆盖。
		args = []any{windowMS, limit, rand.Text()}
	default:
		// 未配置/拼错算法时不能默认放行，也不能默默套用另一种算法。
		return Decision{}, errors.New("不支持的限流算法")
	}

	// 冷却用 String，滑动窗口用 ZSET，不能读写同一个物理 key。
	// 算法切换使用独立额度，不迁移旧记录；只修改 limit 不会改变算法或 key 类型。
	// 本次升级的旧无后缀 key 自然过期，不删除 Redis 中已有数据。
	storageKey := key + ":" + string(algorithm)
	ctx, cancel := context.WithTimeout(ctx, redisTimeout)
	defer cancel()
	// Run 优先 EVALSHA；脚本缓存丢失时才退回 EVAL。这不是再次申请业务名额。
	// KEYS[1] 是 storageKey；args 按顺序成为脚本中的 ARGV[1]、ARGV[2] 等。
	result, err := script.Run(ctx, s.client, []string{storageKey}, args...).Slice()
	if err != nil {
		return Decision{}, err
	}
	if len(result) != 2 {
		return Decision{}, errors.New("限流脚本返回格式不正确")
	}
	// 两个脚本共用返回契约：[是否放行(0/1), 拒绝后至少等待的毫秒数]。
	// Redis 的整数响应被 go-redis 解成 int64，因此这里做类型断言。
	allowed, allowedOK := result[0].(int64)
	waitMS, waitOK := result[1].(int64)
	if !allowedOK || !waitOK || (allowed != 0 && allowed != 1) {
		return Decision{}, errors.New("限流脚本返回值不正确")
	}
	if allowed == 1 {
		if waitMS != 0 {
			return Decision{}, errors.New("放行结果不应包含等待时间")
		}
		return Decision{Allowed: true}, nil
	}
	// 拒绝时必须给出合理的等待时间；异常响应是存储故障，不是正常的限流拒绝。
	if waitMS <= 0 || waitMS > windowMS {
		return Decision{}, errors.New("限流等待时间不正确")
	}
	return Decision{Allowed: false, RetryAfter: time.Duration(waitMS) * time.Millisecond}, nil
}
