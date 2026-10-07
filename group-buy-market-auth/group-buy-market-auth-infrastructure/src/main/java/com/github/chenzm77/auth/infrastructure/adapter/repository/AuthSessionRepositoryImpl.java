package com.github.chenzm77.auth.infrastructure.adapter.repository;

import com.github.chenzm77.auth.domain.model.aggregate.AuthSession;
import com.github.chenzm77.auth.domain.repository.AuthSessionRepository;
import com.github.chenzm77.auth.infrastructure.redis.RedisService;
import com.github.chenzm77.auth.types.common.Constants;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;

@Repository
public class AuthSessionRepositoryImpl implements AuthSessionRepository {

    @Resource
    private RedisService redisService;

    @Override
    public void saveSession(AuthSession authSession, long ttlSeconds) {
        redisService.setValue(Constants.RedisKey.SESSION_PREFIX + authSession.getSessionId(), authSession, ttlSeconds);
    }

    @Override
    public AuthSession findSession(String sessionId) {
        return redisService.getValue(Constants.RedisKey.SESSION_PREFIX + sessionId);
    }

    @Override
    public void deleteSession(String sessionId) {
        redisService.delete(Constants.RedisKey.SESSION_PREFIX + sessionId);
    }
}
