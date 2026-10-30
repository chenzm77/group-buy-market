package com.github.chenzm77.auth.infrastructure.adapter.repository;

import com.github.chenzm77.auth.domain.model.aggregate.AuthSession;
import com.github.chenzm77.auth.domain.repository.AuthSessionRepository;
import com.github.chenzm77.auth.types.common.Constants;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.codec.TypedJsonJacksonCodec;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;
import java.util.concurrent.TimeUnit;

@Repository
public class AuthSessionRepositoryImpl implements AuthSessionRepository {

    // 只给 Session 使用普通 JSON，不携带 Java @class 信息，Go 网关可直接读取。
    // 不修改 Redisson 的全局 codec，refreshToken 等内部数据继续沿用原格式。
    private static final TypedJsonJacksonCodec SESSION_CODEC = new TypedJsonJacksonCodec(AuthSession.class);

    @Resource
    private RedissonClient redissonClient;

    @Override
    public void saveSession(AuthSession authSession, long ttlSeconds) {
        bucket(authSession.getSessionId()).set(authSession, ttlSeconds, TimeUnit.SECONDS);
    }

    @Override
    public AuthSession findSession(String sessionId) {
        return bucket(sessionId).get();
    }

    @Override
    public void deleteSession(String sessionId) {
        bucket(sessionId).delete();
    }

    private RBucket<AuthSession> bucket(String sessionId) {
        return redissonClient.getBucket(Constants.RedisKey.SESSION_PREFIX + sessionId, SESSION_CODEC);
    }
}
