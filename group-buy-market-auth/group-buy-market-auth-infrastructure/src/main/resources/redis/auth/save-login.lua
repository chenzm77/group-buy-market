local loginKey, sessionKey, sessionIndex, refreshIndex = unpack(KEYS)
local loginJson, sessionJson, loginId, sessionTtl, refreshTtl, expectedRefreshToken, sessionPrefix = unpack(ARGV)

-- 续期时，只有仍持有当前刷新凭证的请求才可以替换两张凭证。
if expectedRefreshToken ~= '' then
    local current = redis.call('GET', loginKey)
    if not current then
        return 0
    end
    local login = cjson.decode(current)
    if login.refreshTokenId ~= expectedRefreshToken then
        return 0
    end
    redis.call('DEL', sessionPrefix .. login.sessionId)
end

redis.call('SET', loginKey, loginJson, 'EX', refreshTtl)
redis.call('SET', sessionKey, sessionJson, 'EX', sessionTtl)
redis.call('SET', sessionIndex, loginId, 'EX', sessionTtl)
redis.call('SET', refreshIndex, loginId, 'EX', refreshTtl)
return 1
