package com.github.chenzm77.auth.domain.repository;

import com.github.chenzm77.auth.domain.model.aggregate.LoginSession;

public interface LoginSessionRepository {
    void create(LoginSession login);

    LoginSession findByRefreshToken(String refreshTokenId);

    /** 仅当上一张续期凭证仍有效时，原子替换两张凭证。 */
    boolean rotate(LoginSession previous, LoginSession renewed);

    /** 凭证仍能定位到该次登录时，撤销该次登录的当前凭证。 */
    void revoke(String sessionId, String refreshTokenId);
}
