package com.github.chenzm77.auth.domain.service.impl;

import com.github.chenzm77.auth.domain.model.aggregate.LoginSession;
import com.github.chenzm77.auth.domain.model.vo.UserPrincipal;
import com.github.chenzm77.auth.domain.repository.LoginSessionRepository;
import com.github.chenzm77.auth.domain.service.AuthDomainService;
import com.github.chenzm77.auth.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthDomainServiceImpl implements AuthDomainService {

    private final LoginSessionRepository loginSessions;

    @Override
    public LoginSession login(UserPrincipal account) {
        LoginSession login = LoginSession.start(account);
        loginSessions.create(login);
        log.info("event=auth.login.completed userId={}", login.userId());
        return login;
    }

    @Override
    public LoginSession requireRefreshableLogin(String refreshTokenId) {
        if (StringUtils.isBlank(refreshTokenId)) {
            throw invalidRefreshToken();
        }
        LoginSession login = loginSessions.findByRefreshToken(refreshTokenId);
        if (login == null) {
            log.debug("event=auth.refresh.rejected reason=token_missing_or_expired");
            throw invalidRefreshToken();
        }
        return login;
    }

    @Override
    public LoginSession refresh(LoginSession previous, UserPrincipal account) {
        LoginSession renewed = previous.renew(account);
        if (!loginSessions.rotate(previous, renewed)) {
            throw invalidRefreshToken();
        }
        log.info("event=auth.refresh.completed userId={}", renewed.userId());
        return renewed;
    }

    @Override
    public void logout(String sessionId, String refreshTokenId) {
        boolean sessionProvided = StringUtils.isNotBlank(sessionId);
        boolean refreshTokenProvided = StringUtils.isNotBlank(refreshTokenId);
        if (sessionProvided || refreshTokenProvided) {
            loginSessions.revoke(sessionProvided ? sessionId : "", refreshTokenProvided ? refreshTokenId : "");
        }
        log.info("event=auth.logout.handled sessionProvided={} refreshTokenProvided={}",
                sessionProvided, refreshTokenProvided);
    }

    private static AppException invalidRefreshToken() {
        ResponseCode code = ResponseCode.REFRESH_TOKEN_INVALID;
        return new AppException(code.getCode(), code.getInfo(), code.getCategory());
    }
}
