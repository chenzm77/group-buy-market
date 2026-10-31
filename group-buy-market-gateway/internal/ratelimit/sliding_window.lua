-- 一条记录代表一次获准请求。score 为毫秒时间，member 为本次请求的随机唯一标识。
-- 使用 Redis 时间，多网关实例不依赖各自的本地时钟；相同毫秒也不会覆盖另一条记录。
local window = tonumber(ARGV[1])
local limit = tonumber(ARGV[2])
local clock = redis.call('TIME')
local now = tonumber(clock[1]) * 1000 + math.floor(tonumber(clock[2]) / 1000)

-- 窗口为 (now - window, now]，恰好到期的记录不再占额度。
redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now - window)
if redis.call('ZCARD', KEYS[1]) >= limit then
    local oldest = redis.call('ZRANGE', KEYS[1], 0, 0, 'WITHSCORES')
    return {0, math.max(tonumber(oldest[2]) + window - now, 1)}
end

redis.call('ZADD', KEYS[1], now, ARGV[3])
-- 最后一个名额到期时，整条 key 也可自动清理；被拒绝的请求不延长 TTL。
redis.call('PEXPIRE', KEYS[1], window)
return {1, 0}
