package com.github.chenzm77.auth.domain.repository;

import com.github.chenzm77.auth.domain.model.aggregate.RefreshToken;

public interface RefreshTokenRepository {

    void save(RefreshToken refreshToken, long ttlSeconds);

    RefreshToken findById(String refreshTokenId);

    void deleteById(String refreshTokenId);
}