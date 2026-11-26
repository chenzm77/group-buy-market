package com.github.chenzm77.auth.domain.service.impl;

import com.github.chenzm77.auth.domain.model.aggregate.LoginSession;
import com.github.chenzm77.auth.domain.model.vo.UserPrincipal;
import com.github.chenzm77.auth.domain.repository.LoginSessionRepository;
import com.github.chenzm77.auth.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class AuthDomainServiceImplTest {
    private final LoginSessionRepository repository = mock(LoginSessionRepository.class);
    private final AuthDomainServiceImpl service = new AuthDomainServiceImpl(repository);
    private final UserPrincipal account = UserPrincipal.builder().userId(1L).role("USER").build();

    @Test
    void loginStoresOneAggregateWithBothCredentials() {
        LoginSession login = service.login(account);

        assertEquals(1L, login.userId());
        assertEquals("USER", login.role());
        assertNotNull(login.id());
        assertNotNull(login.sessionId());
        assertNotNull(login.refreshTokenId());
        verify(repository).create(login);
    }

    @Test
    void refreshKeepsTheLoginAndRotatesBothCredentials() {
        LoginSession previous = LoginSession.start(account);
        when(repository.findByRefreshToken(previous.refreshTokenId())).thenReturn(previous);
        when(repository.rotate(eq(previous), any())).thenReturn(true);
        account.setRole("ADMIN");

        LoginSession renewed = service.refresh(service.requireRefreshableLogin(previous.refreshTokenId()), account);

        assertEquals(previous.id(), renewed.id());
        assertNotEquals(previous.sessionId(), renewed.sessionId());
        assertNotEquals(previous.refreshTokenId(), renewed.refreshTokenId());
        assertEquals("ADMIN", renewed.role());
        verify(repository).rotate(previous, renewed);
    }

    @Test
    void bannedAccountCannotRenewTheLogin() {
        LoginSession previous = LoginSession.start(account);
        account.setBanned(true);

        AppException error = assertThrows(AppException.class, () -> service.refresh(previous, account));

        assertEquals(ResponseCode.USER_BANNED.getCode(), error.getCode());
        verifyNoInteractions(repository);
    }

    @Test
    void refreshCannotReturnCredentialsWhenPreviousTokenWasConsumed() {
        LoginSession previous = LoginSession.start(account);

        AppException error = assertThrows(AppException.class, () -> service.refresh(previous, account));

        assertEquals(ResponseCode.REFRESH_TOKEN_INVALID.getCode(), error.getCode());
        verify(repository).rotate(eq(previous), any());
    }

    @Test
    void logoutAllowsEitherCredentialToLocateTheLogin() {
        service.logout("session-id", null);
        service.logout(null, "refresh-id");
        service.logout(null, null);

        verify(repository).revoke("session-id", "");
        verify(repository).revoke("", "refresh-id");
        verifyNoMoreInteractions(repository);
    }
}
