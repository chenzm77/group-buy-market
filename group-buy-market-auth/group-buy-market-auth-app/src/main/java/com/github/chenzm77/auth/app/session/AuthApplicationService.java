package com.github.chenzm77.auth.app.session;

import com.github.chenzm77.auth.api.v1_0_0.dto.AuthCredentialDTO;
import com.github.chenzm77.auth.api.v1_0_0.dto.AuthTokenIssueResultDTO;
import com.github.chenzm77.auth.api.v1_0_0.dto.AuthUserDTO;
import com.github.chenzm77.auth.api.v1_0_0.dto.PhoneCodeAuthRequestDTO;
import com.github.chenzm77.auth.api.v1_0_0.dto.SendVerifyCodeRequestDTO;
import com.github.chenzm77.auth.domain.model.aggregate.AuthSession;
import com.github.chenzm77.auth.domain.model.aggregate.RefreshToken;
import com.github.chenzm77.auth.domain.model.vo.IssuedCredentials;
import com.github.chenzm77.auth.domain.service.AuthDomainService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

@Service
public class AuthApplicationService {

    @Resource
    private AuthDomainService authDomainService;

    public void sendVerifyCode(SendVerifyCodeRequestDTO request) {
        authDomainService.sendVerifyCode(request.getPhone());
    }

    public AuthTokenIssueResultDTO login(PhoneCodeAuthRequestDTO request) {
        return toResponse(authDomainService.login(request.getPhone(), request.getCode()));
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
