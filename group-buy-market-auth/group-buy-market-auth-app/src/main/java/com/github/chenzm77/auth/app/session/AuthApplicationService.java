package com.github.chenzm77.auth.app.session;

import com.github.chenzm77.auth.api.dto.AuthCredentialDTO;
import com.github.chenzm77.auth.api.dto.AuthTokenIssueResultDTO;
import com.github.chenzm77.auth.api.dto.AuthUserDTO;
import com.github.chenzm77.auth.domain.session.model.aggregate.AuthSession;
import com.github.chenzm77.auth.domain.session.service.AuthDomainService;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;

@Service
public class AuthApplicationService {

    @Resource
    private AuthDomainService authDomainService;

    public void sendVerifyCode(String phone) {
        authDomainService.sendVerifyCode(phone);
    }

    public AuthTokenIssueResultDTO login(String phone, String code) {
        AuthDomainService.SessionCreateResult result = authDomainService.login(phone, code);
        return toTokenIssueResult(result);
    }

    public AuthTokenIssueResultDTO refresh(String refreshTokenId) {
        AuthDomainService.SessionCreateResult result = authDomainService.refresh(refreshTokenId);
        return toTokenIssueResult(result);
    }

    public void logout(String sessionId, String refreshTokenId) {
        authDomainService.logout(sessionId, refreshTokenId);
    }

    private AuthTokenIssueResultDTO toTokenIssueResult(AuthDomainService.SessionCreateResult result) {
        AuthSession s = result.getAuthSession();
        return AuthTokenIssueResultDTO.builder()
                .user(AuthUserDTO.builder()
                        .userId(s.getUserId()).phone(s.getPhone())
                        .nickname(s.getNickname()).avatar(s.getAvatar())
                        .role(s.getRole()).build())
                .credential(AuthCredentialDTO.builder()
                        .sessionId(s.getSessionId())
                        .refreshTokenId(result.getRefreshTokenId())
                        .sessionTtlSeconds(result.getSessionTtlSeconds())
                        .refreshTokenTtlSeconds(result.getRefreshTokenTtlSeconds())
                        .build())
                .build();
    }
}