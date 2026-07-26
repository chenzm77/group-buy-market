package com.github.chenzm77.auth.app.session;

import com.github.chenzm77.auth.api.dto.AuthCredentialDTO;
import com.github.chenzm77.auth.api.dto.AuthTokenIssueResultDTO;
import com.github.chenzm77.auth.api.dto.AuthUserDTO;
import com.github.chenzm77.auth.domain.session.model.result.SessionIssueResult;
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
        return toResponse(authDomainService.login(phone, code));
    }

    public AuthTokenIssueResultDTO refresh(String refreshTokenId) {
        return toResponse(authDomainService.refresh(refreshTokenId));
    }

    public void logout(String sessionId, String refreshTokenId) {
        authDomainService.logout(sessionId, refreshTokenId);
    }

    private AuthTokenIssueResultDTO toResponse(SessionIssueResult r) {
        return AuthTokenIssueResultDTO.builder()
                .user(AuthUserDTO.builder()
                        .userId(r.getUserId()).phone(r.getPhone())
                        .nickname(r.getNickname()).avatar(r.getAvatar())
                        .role(r.getRole()).build())
                .credential(AuthCredentialDTO.builder()
                        .sessionId(r.getSessionId())
                        .refreshTokenId(r.getRefreshTokenId())
                        .sessionTtlSeconds(r.getSessionTtlSeconds())
                        .refreshTokenTtlSeconds(r.getRefreshTokenTtlSeconds())
                        .build())
                .build();
    }
}
