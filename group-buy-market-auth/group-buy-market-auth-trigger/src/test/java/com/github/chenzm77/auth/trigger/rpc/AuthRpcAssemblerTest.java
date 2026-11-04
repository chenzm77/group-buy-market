package com.github.chenzm77.auth.trigger.rpc;

import com.github.chenzm77.auth.domain.model.aggregate.AuthSession;
import com.github.chenzm77.auth.domain.model.aggregate.RefreshToken;
import com.github.chenzm77.auth.domain.model.vo.IssuedCredentials;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AuthRpcAssemblerTest {
    @Test
    void credentialsKeepTheExistingUserAndTokenEnvelope() {
        var result = IssuedCredentials.builder()
                .authSession(AuthSession.builder().userId(7L).publicUserId("public-7").phone("13800000000")
                        .nickname("用户").avatar("avatar").role("USER").sessionId("session").build())
                .refreshToken(RefreshToken.builder().refreshTokenId("refresh").userId(7L).build())
                .sessionTtlSeconds(60).refreshTokenTtlSeconds(600).build();

        var response = AuthRpcAssembler.toResponse(result);

        assertEquals("public-7", response.getUser().getPublicUserId());
        assertEquals("13800000000", response.getUser().getPhone());
        assertEquals("用户", response.getUser().getNickname());
        assertEquals("avatar", response.getUser().getAvatar());
        assertEquals("USER", response.getUser().getRole());
        assertEquals("session", response.getCredential().getSessionId());
        assertEquals("refresh", response.getCredential().getRefreshTokenId());
        assertEquals(60L, response.getCredential().getSessionTtlSeconds());
        assertEquals(600L, response.getCredential().getRefreshTokenTtlSeconds());
    }
}
