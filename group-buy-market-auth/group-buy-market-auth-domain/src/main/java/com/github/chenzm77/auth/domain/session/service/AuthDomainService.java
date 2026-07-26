package com.github.chenzm77.auth.domain.session.service;

import com.github.chenzm77.auth.domain.session.model.aggregate.AuthSession;

public interface AuthDomainService {

    void sendVerifyCode(String phone);

    /** 验证码登录，用户不存在则自动注册 */
    SessionCreateResult login(String phone, String code);

    SessionCreateResult refresh(String refreshTokenId);

    void logout(String sessionId, String refreshTokenId);

    class SessionCreateResult {
        private final AuthSession authSession;
        private final String refreshTokenId;
        private final Long sessionTtlSeconds;
        private final Long refreshTokenTtlSeconds;

        public SessionCreateResult(AuthSession authSession, String refreshTokenId,
                                    Long sessionTtlSeconds, Long refreshTokenTtlSeconds) {
            this.authSession = authSession;
            this.refreshTokenId = refreshTokenId;
            this.sessionTtlSeconds = sessionTtlSeconds;
            this.refreshTokenTtlSeconds = refreshTokenTtlSeconds;
        }

        public AuthSession getAuthSession() { return authSession; }
        public String getRefreshTokenId() { return refreshTokenId; }
        public Long getSessionTtlSeconds() { return sessionTtlSeconds; }
        public Long getRefreshTokenTtlSeconds() { return refreshTokenTtlSeconds; }
    }
}
