package com.github.chenzm77.auth.app.session;

import com.github.chenzm77.auth.api.dto.AuthCredentialDTO;
import com.github.chenzm77.auth.api.dto.AuthTokenIssueResultDTO;
import com.github.chenzm77.auth.api.dto.AuthUserDTO;
import com.github.chenzm77.auth.api.dto.PhoneCodeAuthRequestDTO;
import com.github.chenzm77.auth.api.dto.SendVerifyCodeRequestDTO;
import com.github.chenzm77.auth.app.acl.SmsVerifyProvider;
import com.github.chenzm77.auth.app.acl.UserProfileProvider;
import com.github.chenzm77.auth.app.port.AccountBanWriter;
import com.github.chenzm77.auth.domain.model.aggregate.LoginSession;
import com.github.chenzm77.auth.domain.model.vo.PhoneNumber;
import com.github.chenzm77.auth.domain.model.vo.UserPrincipal;
import com.github.chenzm77.auth.domain.service.AuthDomainService;
import com.github.chenzm77.auth.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthApplicationService {

    private final AuthDomainService authDomainService;
    private final SmsVerifyProvider smsVerifyProvider;
    private final UserProfileProvider userProfileProvider;
    private final AccountBanWriter accountBanWriter;

    public void sendVerifyCode(SendVerifyCodeRequestDTO request) {
        smsVerifyProvider.sendVerifyCode(new PhoneNumber(request.getPhone()));
    }

    public AuthTokenIssueResultDTO login(PhoneCodeAuthRequestDTO request) {
        PhoneNumber phone = new PhoneNumber(request.getPhone());
        String code = request.getCode();
        if (StringUtils.isBlank(code) || !smsVerifyProvider.checkVerifyCode(phone, code)) {
            log.warn("event=auth.login.rejected reason=verification_failed");
            throw failure(ResponseCode.VERIFY_CODE_ERROR);
        }

        UserPrincipal account = userProfileProvider.findByPhone(phone);
        if (account == null) {
            account = userProfileProvider.createByPhone(phone);
            if (account == null) {
                throw failure(ResponseCode.SYSTEM_ERROR);
            }
        }
        return toResponse(account, authDomainService.login(account));
    }

    public AuthTokenIssueResultDTO refresh(String refreshTokenId) {
        LoginSession previous = authDomainService.requireRefreshableLogin(refreshTokenId);
        UserPrincipal account = userProfileProvider.findById(previous.userId());
        return toResponse(account, authDomainService.refresh(previous, account));
    }

    public void logout(String sessionId, String refreshTokenId) {
        authDomainService.logout(sessionId, refreshTokenId);
    }

    public void recordAccountBan(Long userId) {
        if (userId == null || userId <= 0) {
            throw failure(ResponseCode.PARAM_ERROR);
        }
        accountBanWriter.markBanned(userId);
        log.info("event=auth.account_ban.recorded userId={}", userId);
    }

    private AuthTokenIssueResultDTO toResponse(UserPrincipal account, LoginSession login) {
        return AuthTokenIssueResultDTO.builder()
                .user(AuthUserDTO.builder()
                        .publicUserId(account.getPublicUserId()).phone(account.getPhone())
                        .nickname(account.getNickname()).avatar(account.getAvatar())
                        .role(account.getRole()).build())
                .credential(AuthCredentialDTO.builder()
                        .sessionId(login.sessionId())
                        .refreshTokenId(login.refreshTokenId())
                        .sessionTtlSeconds(LoginSession.SESSION_TTL_SECONDS)
                        .refreshTokenTtlSeconds(LoginSession.REFRESH_TOKEN_TTL_SECONDS)
                        .build())
                .build();
    }

    private static AppException failure(ResponseCode code) {
        return new AppException(code.getCode(), code.getInfo(), code.getCategory());
    }
}
