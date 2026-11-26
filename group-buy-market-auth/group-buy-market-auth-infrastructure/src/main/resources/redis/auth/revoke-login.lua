local refreshIndex, sessionIndex = unpack(KEYS)
local loginPrefix, sessionPrefix = unpack(ARGV)
local loginId = redis.call('GET', refreshIndex) or redis.call('GET', sessionIndex)
if not loginId then
    return 0
end

local loginKey = loginPrefix .. loginId
local current = redis.call('GET', loginKey)
if not current then
    return 0
end

-- 退出撤销这次登录当前的凭证，即使请求带来的是刚轮换掉的旧凭证。
redis.call('DEL', loginKey, sessionPrefix .. cjson.decode(current).sessionId)
return 1
