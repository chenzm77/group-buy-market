package com.github.chenzm77.auth.app.session;

import com.github.chenzm77.auth.domain.model.vo.IssuedCredentials;
import com.github.chenzm77.auth.domain.service.AuthDomainService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

@Service
public class AuthApplicationService {

    @Resource
    private AuthDomainService authDomainService;

    public void sendVerifyCode(String phone) {
        authDomainService.sendVerifyCode(phone);
    }

    public IssuedCredentials login(String phone, String code) {
        return authDomainService.login(phone, code);
    }

    public IssuedCredentials refresh(String refreshTokenId) {
        return authDomainService.refresh(refreshTokenId);
    }

    public void logout(String sessionId, String refreshTokenId) {
        authDomainService.logout(sessionId, refreshTokenId);
    }
}
