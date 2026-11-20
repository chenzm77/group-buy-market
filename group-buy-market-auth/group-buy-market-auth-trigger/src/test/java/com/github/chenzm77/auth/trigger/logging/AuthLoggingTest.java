package com.github.chenzm77.auth.trigger.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.aliyun.dypnsapi20170525.Client;
import com.github.chenzm77.auth.domain.acl.SmsVerifyProvider;
import com.github.chenzm77.auth.domain.acl.UserProfileProvider;
import com.github.chenzm77.auth.domain.model.vo.PhoneNumber;
import com.github.chenzm77.auth.domain.model.vo.IssuedCredentials;
import com.github.chenzm77.auth.domain.model.vo.UserPrincipal;
import com.github.chenzm77.auth.domain.repository.AuthSessionRepository;
import com.github.chenzm77.auth.domain.repository.RefreshTokenRepository;
import com.github.chenzm77.auth.domain.service.impl.AuthDomainServiceImpl;
import com.github.chenzm77.auth.infrastructure.adapter.acl.AliyunPnvsSmsVerifyProvider;
import com.github.chenzm77.auth.infrastructure.adapter.acl.UserServiceProfileProvider;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.user.api.v1_0_0.IUserService;
import com.github.chenzm77.user.api.v1_0_0.dto.UserResponseDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class AuthLoggingTest {
    private static final String PHONE = "13800138000";
    private static final String CODE = "564321";
    private static final String PRIVATE_DETAILS = "private-token-and-phone-13800138000";
    private final ListAppender<ILoggingEvent> events = new ListAppender<>();
    private final Map<Logger, Level> levels = new HashMap<>();
    private final Map<Logger, Boolean> additive = new HashMap<>();

    @BeforeEach
    void capture() {
        events.start();
        for (Class<?> type : List.of(AuthDomainServiceImpl.class, AliyunPnvsSmsVerifyProvider.class,
                UserServiceProfileProvider.class)) {
            Logger logger = (Logger) LoggerFactory.getLogger(type);
            levels.put(logger, logger.getLevel());
            additive.put(logger, logger.isAdditive());
            logger.setLevel(Level.DEBUG);
            logger.setAdditive(false);
            logger.addAppender(events);
        }
    }

    @AfterEach
    void release() {
        levels.forEach((logger, level) -> {
            logger.detachAppender(events);
            logger.setLevel(level);
            logger.setAdditive(additive.get(logger));
        });
        events.stop();
    }

    @Test
    void loginLogsUserIdButNeverCredentialsOrPhone() {
        SmsVerifyProvider sms = mock(SmsVerifyProvider.class);
        UserProfileProvider users = mock(UserProfileProvider.class);
        when(sms.checkVerifyCode(any(), eq(CODE))).thenReturn(true);
        when(users.findByPhone(any())).thenReturn(UserPrincipal.builder()
                .userId(101L).phone(PHONE).role("USER").status(1).build());
        AuthDomainServiceImpl service = domain(sms, users);

        IssuedCredentials result = service.login(PHONE, CODE);

        assertThat(result.getAuthSession().getUserId()).isEqualTo(101L);
        assertEvent(Level.INFO, "event=auth.login.completed userId=101");
        assertThat(messages()).doesNotContain(result.getAuthSession().getSessionId(),
                result.getRefreshToken().getRefreshTokenId());
        assertPrivateDataAbsent();
    }

    @Test
    void rejectedCodeRemainsABusinessExceptionAndDoesNotCreateSession() {
        UserProfileProvider users = mock(UserProfileProvider.class);
        AuthDomainServiceImpl service = domain(mock(SmsVerifyProvider.class), users);

        assertThatThrownBy(() -> service.login(PHONE, CODE)).isInstanceOf(AppException.class);

        assertEvent(Level.WARN, "event=auth.login.rejected reason=verification_failed");
        verifyNoInteractions(users);
        assertPrivateDataAbsent();
    }

    @Test
    void providerErrorDoesNotLeakSdkExceptionText() throws Exception {
        Client client = mock(Client.class);
        when(client.sendSmsVerifyCodeWithOptions(any(), any()))
                .thenThrow(new IllegalStateException(PRIVATE_DETAILS));
        AliyunPnvsSmsVerifyProvider provider = new AliyunPnvsSmsVerifyProvider();
        ReflectionTestUtils.setField(provider, "aliyunPnvsClient", client);

        assertThatThrownBy(() -> provider.sendVerifyCode(new PhoneNumber(PHONE)))
                .isInstanceOf(AppException.class);

        assertEvent(Level.ERROR, "event=auth.sms.send.error exceptionType=IllegalStateException");
        assertThat(events.list).allMatch(event -> event.getThrowableProxy() == null);
        assertPrivateDataAbsent();
    }

    @Test
    void createUserFallbackLogsWarningWithoutChangingTheRetry() {
        IUserService rpc = mock(IUserService.class);
        when(rpc.createUserByPhone(PHONE)).thenThrow(new IllegalStateException(PRIVATE_DETAILS));
        when(rpc.queryUserByPhone(PHONE)).thenReturn(UserResponseDTO.builder().id(101L).phone(PHONE).build());
        UserServiceProfileProvider provider = new UserServiceProfileProvider();
        ReflectionTestUtils.setField(provider, "userService", rpc);

        assertThat(provider.createByPhone(new PhoneNumber(PHONE)).getUserId()).isEqualTo(101L);

        assertEvent(Level.WARN, "event=auth.user_creation.retry_lookup exceptionType=IllegalStateException");
        verify(rpc).queryUserByPhone(PHONE);
        assertPrivateDataAbsent();
    }

    private AuthDomainServiceImpl domain(SmsVerifyProvider sms, UserProfileProvider users) {
        AuthDomainServiceImpl service = new AuthDomainServiceImpl();
        ReflectionTestUtils.setField(service, "smsVerifyProvider", sms);
        ReflectionTestUtils.setField(service, "userProfileProvider", users);
        ReflectionTestUtils.setField(service, "authSessionRepository", mock(AuthSessionRepository.class));
        ReflectionTestUtils.setField(service, "refreshTokenRepository", mock(RefreshTokenRepository.class));
        return service;
    }

    private void assertEvent(Level level, String message) {
        assertThat(events.list).anyMatch(event -> event.getLevel() == level
                && event.getFormattedMessage().equals(message));
    }

    private String messages() {
        return String.join("\n", events.list.stream().map(ILoggingEvent::getFormattedMessage).toList());
    }

    private void assertPrivateDataAbsent() {
        assertThat(messages()).doesNotContain(PHONE, CODE, PRIVATE_DETAILS);
    }
}
