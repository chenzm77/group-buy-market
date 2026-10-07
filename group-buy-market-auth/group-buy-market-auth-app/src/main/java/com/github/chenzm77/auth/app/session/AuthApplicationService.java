package com.github.chenzm77.auth.app.session;

import com.github.chenzm77.auth.api.dto.AuthCredentialDTO;
import com.github.chenzm77.auth.api.dto.AuthTokenIssueResultDTO;
import com.github.chenzm77.auth.api.dto.AuthUserDTO;
import com.github.chenzm77.auth.domain.model.aggregate.AuthSession;
import com.github.chenzm77.auth.domain.model.aggregate.RefreshToken;
import com.github.chenzm77.auth.domain.model.vo.IssuedCredentials;
import com.github.chenzm77.auth.domain.service.AuthDomainService;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;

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

    private AuthTokenIssueResultDTO toResponse(IssuedCredentials issuedCredentials) {
        AuthSession authSession = issuedCredentials.getAuthSession();
        RefreshToken refreshToken = issuedCredentials.getRefreshToken();
        return AuthTokenIssueResultDTO.builder()
                .user(AuthUserDTO.builder()
                        .publicUserId(authSession.getPublicUserId()).phone(authSession.getPhone())
                        .nickname(authSession.getNickname()).avatar(authSession.getAvatar())
                        .role(authSession.getRole()).build())
                .credential(AuthCredentialDTO.builder()
                        .sessionId(authSession.getSessionId())
                        .refreshTokenId(refreshToken.getRefreshTokenId())
                        .sessionTtlSeconds(issuedCredentials.getSessionTtlSeconds())
                        .refreshTokenTtlSeconds(issuedCredentials.getRefreshTokenTtlSeconds())
                        .build())
                .build();
    }
}
