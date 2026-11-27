package com.github.chenzm77.auth.domain.model.aggregate;

import com.github.chenzm77.auth.domain.model.vo.UserPrincipal;
import com.github.chenzm77.auth.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;

import java.util.UUID;

/** 一次登录及其当前的两张凭证。续期沿用登录 ID。 */
public record LoginSession(String id, long userId, String sessionId, String role, String refreshTokenId) {
    public static final long SESSION_TTL_SECONDS = 30 * 60L;
    public static final long REFRESH_TOKEN_TTL_SECONDS = 7 * 24 * 60 * 60L;

    public static LoginSession start(UserPrincipal account) {
        ensureMaySignIn(account);
        String loginId = UUID.randomUUID().toString();
        String sessionId = UUID.randomUUID().toString();
        String refreshTokenId = UUID.randomUUID().toString();
        return new LoginSession(loginId, account.getUserId(), sessionId, account.getRole(), refreshTokenId);
    }

    public LoginSession renew(UserPrincipal account) {
        ensureMaySignIn(account);
        if (account.getUserId() != userId) {
            throw failure(ResponseCode.REFRESH_TOKEN_INVALID);
        }

        String newSessionId = UUID.randomUUID().toString();
        String newRefreshTokenId = UUID.randomUUID().toString();
        return new LoginSession(id, userId, newSessionId, account.getRole(), newRefreshTokenId);
    }

    private static void ensureMaySignIn(UserPrincipal account) {
        if (account == null || account.getUserId() == null) {
            throw failure(ResponseCode.USER_NOT_FOUND);
        }
        if (account.isBanned()) {
            throw failure(ResponseCode.USER_BANNED);
        }
    }

    private static AppException failure(ResponseCode code) {
        return new AppException(code.getCode(), code.getInfo(), code.getCategory());
    }
}
