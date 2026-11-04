package com.github.chenzm77.auth.trigger.rpc;

import com.github.chenzm77.auth.api.dto.AuthCredentialDTO;
import com.github.chenzm77.auth.api.dto.AuthTokenIssueResultDTO;
import com.github.chenzm77.auth.api.dto.AuthUserDTO;
import com.github.chenzm77.auth.domain.model.aggregate.AuthSession;
import com.github.chenzm77.auth.domain.model.aggregate.RefreshToken;
import com.github.chenzm77.auth.domain.model.vo.IssuedCredentials;

/** RPC 契约与内部模型的显式适配；只转换数据，不承接事务或业务规则。 */
final class AuthRpcAssembler {

    private AuthRpcAssembler() {
    }

    static AuthTokenIssueResultDTO toResponse(IssuedCredentials issuedCredentials) {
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

