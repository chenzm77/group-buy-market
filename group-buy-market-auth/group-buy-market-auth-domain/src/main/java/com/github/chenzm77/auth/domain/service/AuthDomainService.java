package com.github.chenzm77.auth.domain.service;

import com.github.chenzm77.auth.domain.model.aggregate.LoginSession;
import com.github.chenzm77.auth.domain.model.vo.UserPrincipal;

public interface AuthDomainService {
    LoginSession login(UserPrincipal account);

    LoginSession requireRefreshableLogin(String refreshTokenId);

    LoginSession refresh(LoginSession previous, UserPrincipal account);

    void logout(String sessionId, String refreshTokenId);
}
