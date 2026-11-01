package com.github.chenzm77.auth.domain.service.impl;

import com.github.chenzm77.auth.domain.model.aggregate.RefreshToken;
import com.github.chenzm77.auth.domain.model.vo.PhoneNumber;
import com.github.chenzm77.auth.domain.model.vo.UserPrincipal;
import com.github.chenzm77.auth.domain.repository.AuthSessionRepository;
import com.github.chenzm77.auth.domain.acl.SmsVerifyProvider;
import com.github.chenzm77.auth.domain.acl.UserProfileProvider;
import com.github.chenzm77.auth.domain.model.aggregate.AuthSession;
import com.github.chenzm77.auth.domain.model.vo.IssuedCredentials;
import com.github.chenzm77.auth.domain.repository.RefreshTokenRepository;
import com.github.chenzm77.auth.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthDomainServiceImplTest {

    @Mock private SmsVerifyProvider smsVerifyProvider;
    @Mock private UserProfileProvider userProfileProvider;
    @Mock private AuthSessionRepository authSessionRepository;
    @Mock private RefreshTokenRepository refreshTokenRepository;

    private AuthDomainServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new AuthDomainServiceImpl();
        ReflectionTestUtils.setField(service, "smsVerifyProvider", smsVerifyProvider);
        ReflectionTestUtils.setField(service, "userProfileProvider", userProfileProvider);
        ReflectionTestUtils.setField(service, "authSessionRepository", authSessionRepository);
        ReflectionTestUtils.setField(service, "refreshTokenRepository", refreshTokenRepository);
    }

    @Test
    void failedVerificationDoesNotLookUpUserOrIssueCredentials() {
        when(smsVerifyProvider.checkVerifyCode(any(PhoneNumber.class), eq("123456"))).thenReturn(false);

        AppException error = assertThrows(AppException.class, () -> service.login("13800000000", "123456"));

        assertEquals(ResponseCode.VERIFY_CODE_ERROR.getCode(), error.getCode());
        verifyNoInteractions(userProfileProvider, authSessionRepository, refreshTokenRepository);
    }

    @Test
    void loginIssuesAndStoresIndependentCredentials() {
        UserPrincipal principal = principal();
        when(smsVerifyProvider.checkVerifyCode(any(PhoneNumber.class), eq("123456"))).thenReturn(true);
        when(userProfileProvider.findByPhone(any(PhoneNumber.class))).thenReturn(principal);

        IssuedCredentials issued = service.login("13072092157", "123456");

        assertNotNull(issued.getAuthSession().getSessionId());
        assertNotNull(issued.getRefreshToken().getRefreshTokenId());
        assertEquals(principal.getUserId(), issued.getAuthSession().getUserId());
        assertEquals(principal.getUserId(), issued.getRefreshToken().getUserId());
        verify(authSessionRepository).saveSession(issued.getAuthSession(), 1800L);
        verify(refreshTokenRepository).save(issued.getRefreshToken(), 604800L);
    }

    @Test
    void refreshRotatesRefreshTokenAndIssuesNewSession() {
        RefreshToken oldToken = RefreshToken.builder()
                .refreshTokenId("old-token")
                .userId(1L)
                .issuedAt(1L)
                .build();
        when(refreshTokenRepository.findById("old-token")).thenReturn(oldToken);
        when(userProfileProvider.findById(1L)).thenReturn(principal());

        IssuedCredentials issued = service.refresh("old-token");

        verify(refreshTokenRepository).deleteById("old-token");
        verify(authSessionRepository).saveSession(any(AuthSession.class), eq(1800L));
        ArgumentCaptor<RefreshToken> tokenCaptor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).save(tokenCaptor.capture(), eq(604800L));
        assertNotEquals("old-token", tokenCaptor.getValue().getRefreshTokenId());
        assertEquals(tokenCaptor.getValue(), issued.getRefreshToken());
    }

    private UserPrincipal principal() {
        return UserPrincipal.builder()
                .userId(1L)
                .phone("13072092157")
                .nickname("tester")
                .role("USER")
                .status(1)
                .build();
    }
}
