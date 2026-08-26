package com.github.chenzm77.auth.domain.model.vo;

import com.github.chenzm77.auth.domain.model.aggregate.AuthSession;
import com.github.chenzm77.auth.domain.model.aggregate.RefreshToken;
import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class IssuedCredentials {
    AuthSession authSession;
    RefreshToken refreshToken;
    long sessionTtlSeconds;
    long refreshTokenTtlSeconds;
}