package com.github.chenzm77.auth.domain.service.impl;

import com.github.chenzm77.auth.domain.model.vo.PhoneNumber;
import com.github.chenzm77.auth.domain.repository.AuthSessionRepository;
import com.github.chenzm77.auth.domain.acl.SmsVerifyProvider;
import com.github.chenzm77.auth.domain.acl.UserProfileProvider;
import com.github.chenzm77.auth.domain.model.aggregate.AuthSession;
import com.github.chenzm77.auth.domain.model.aggregate.RefreshToken;
import com.github.chenzm77.auth.domain.model.vo.IssuedCredentials;
import com.github.chenzm77.auth.domain.model.vo.UserPrincipal;
import com.github.chenzm77.auth.domain.repository.RefreshTokenRepository;
import com.github.chenzm77.auth.domain.service.AuthDomainService;
import com.github.chenzm77.auth.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;

@Slf4j
@Service
public class AuthDomainServiceImpl implements AuthDomainService {

    private static final long SESSION_TTL_SECONDS = 30 * 60L;
    private static final long REFRESH_TOKEN_TTL_SECONDS = 7 * 24 * 60 * 60L;

    @Resource
    private SmsVerifyProvider smsVerifyProvider;
    @Resource
    private UserProfileProvider userProfileProvider;
    @Resource
    private AuthSessionRepository authSessionRepository;
    @Resource
    private RefreshTokenRepository refreshTokenRepository;

    @Override
    public void sendVerifyCode(String phone) {
        smsVerifyProvider.sendVerifyCode(new PhoneNumber(phone));
    }

    @Override
    public IssuedCredentials login(String phone, String code) {
        PhoneNumber phoneNumber = new PhoneNumber(phone);
        checkCode(phoneNumber, code);

        UserPrincipal userPrincipal = userProfileProvider.findByPhone(phoneNumber);
        if (userPrincipal == null) {
            userPrincipal = userProfileProvider.createByPhone(phoneNumber);
        }
        if (userPrincipal == null) {
            throw new AppException(
                    ResponseCode.SYSTEM_ERROR.getCode(),
                    ResponseCode.SYSTEM_ERROR.getInfo(),
                    ResponseCode.SYSTEM_ERROR.getCategory());
        }
        IssuedCredentials credentials = issueCredentials(userPrincipal);
        log.info("event=auth.login.completed userId={}", userPrincipal.getUserId());
        return credentials;
    }

    @Override
    public IssuedCredentials refresh(String refreshTokenId) {
        if (StringUtils.isBlank(refreshTokenId)) {
            throw new AppException(
                    ResponseCode.REFRESH_TOKEN_INVALID.getCode(),
                    ResponseCode.REFRESH_TOKEN_INVALID.getInfo(),
                    ResponseCode.REFRESH_TOKEN_INVALID.getCategory());
        }
        RefreshToken refreshToken = refreshTokenRepository.findById(refreshTokenId);
        if (refreshToken == null) {
            log.debug("event=auth.refresh.rejected reason=token_missing_or_expired");
            throw new AppException(
                    ResponseCode.REFRESH_TOKEN_INVALID.getCode(),
                    ResponseCode.REFRESH_TOKEN_INVALID.getInfo(),
                    ResponseCode.REFRESH_TOKEN_INVALID.getCategory());
        }
        UserPrincipal userPrincipal = userProfileProvider.findById(refreshToken.getUserId());
        if (userPrincipal == null) {
            throw new AppException(
                    ResponseCode.USER_NOT_FOUND.getCode(),
                    ResponseCode.USER_NOT_FOUND.getInfo(),
                    ResponseCode.USER_NOT_FOUND.getCategory());
        }
        refreshTokenRepository.deleteById(refreshTokenId);
        IssuedCredentials credentials = issueCredentials(userPrincipal);
        log.info("event=auth.refresh.completed userId={}", userPrincipal.getUserId());
        return credentials;
    }

    @Override
    public void logout(String sessionId, String refreshTokenId) {
        if (StringUtils.isNotBlank(sessionId)) {
            authSessionRepository.deleteSession(sessionId);
        }
        if (StringUtils.isNotBlank(refreshTokenId)) {
            refreshTokenRepository.deleteById(refreshTokenId);
        }
        log.info("event=auth.logout.handled sessionProvided={} refreshTokenProvided={}",
                StringUtils.isNotBlank(sessionId), StringUtils.isNotBlank(refreshTokenId));
    }

    private void checkCode(PhoneNumber phoneNumber, String code) {
        if (StringUtils.isBlank(code) || !smsVerifyProvider.checkVerifyCode(phoneNumber, code)) {
            log.warn("event=auth.login.rejected reason=verification_failed");
            throw new AppException(
                    ResponseCode.VERIFY_CODE_ERROR.getCode(),
                    ResponseCode.VERIFY_CODE_ERROR.getInfo(),
                    ResponseCode.VERIFY_CODE_ERROR.getCategory());
        }
    }

    private IssuedCredentials issueCredentials(UserPrincipal userPrincipal) {
        AuthSession authSession = AuthSession.create(userPrincipal);
        RefreshToken refreshToken = RefreshToken.issue(userPrincipal.getUserId());
        authSessionRepository.saveSession(authSession, SESSION_TTL_SECONDS);
        refreshTokenRepository.save(refreshToken, REFRESH_TOKEN_TTL_SECONDS);
        return IssuedCredentials.builder()
                .authSession(authSession)
                .refreshToken(refreshToken)
                .sessionTtlSeconds(SESSION_TTL_SECONDS)
                .refreshTokenTtlSeconds(REFRESH_TOKEN_TTL_SECONDS)
                .build();
    }
}
