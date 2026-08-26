package com.github.chenzm77.auth.domain.service;

import com.github.chenzm77.auth.domain.model.vo.IssuedCredentials;

public interface AuthDomainService {

    void sendVerifyCode(String phone);

    /** 验证码登录，用户不存在则自动注册 */
    IssuedCredentials login(String phone, String code);

    IssuedCredentials refresh(String refreshTokenId);

    void logout(String sessionId, String refreshTokenId);
}
