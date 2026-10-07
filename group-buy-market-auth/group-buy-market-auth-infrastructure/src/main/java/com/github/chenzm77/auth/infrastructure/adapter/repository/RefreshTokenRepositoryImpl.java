package com.github.chenzm77.auth.infrastructure.adapter.repository;

import com.github.chenzm77.auth.domain.model.aggregate.RefreshToken;
import com.github.chenzm77.auth.domain.repository.RefreshTokenRepository;
import com.github.chenzm77.auth.infrastructure.redis.RedisService;
import com.github.chenzm77.auth.types.common.Constants;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;

@Repository
public class RefreshTokenRepositoryImpl implements RefreshTokenRepository {

    @Resource
    private RedisService redisService;

    @Override
    public void save(RefreshToken refreshToken, long ttlSeconds) {
        redisService.setValue(Constants.RedisKey.REFRESH_TOKEN_PREFIX + refreshToken.getRefreshTokenId(),
                refreshToken, ttlSeconds);
    }

    @Override
    public RefreshToken findById(String refreshTokenId) {
        return redisService.getValue(Constants.RedisKey.REFRESH_TOKEN_PREFIX + refreshTokenId);
    }

    @Override
    public void deleteById(String refreshTokenId) {
        redisService.delete(Constants.RedisKey.REFRESH_TOKEN_PREFIX + refreshTokenId);
    }
}