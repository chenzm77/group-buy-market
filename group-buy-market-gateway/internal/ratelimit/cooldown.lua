-- KEYS[1] 是本操作 + 本手机号的独立 key；ARGV[1] 是冷却毫秒数。
-- SET 同时完成“不存在才设置”和“设置过期时间”，不会先 GET 再 SET。
if redis.call('SET', KEYS[1], '1', 'NX', 'PX', ARGV[1]) then
    return {1, 0}
end

-- 拒绝不续期，否则连续点击会把冷却时间无限延长。
local ttl = redis.call('PTTL', KEYS[1])
if ttl < 0 then
    return redis.error_reply('invalid cooldown TTL')
end
return {0, math.max(ttl, 1)}
