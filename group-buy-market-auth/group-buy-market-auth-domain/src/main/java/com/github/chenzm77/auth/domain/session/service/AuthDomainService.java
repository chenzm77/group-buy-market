package com.github.chenzm77.auth.domain.session.service;

import com.github.chenzm77.auth.domain.session.model.result.SessionIssueResult;

public interface AuthDomainService {

    void sendVerifyCode(String phone);

    /** 验证码登录，用户不存在则自动注册 */
    SessionIssueResult login(String phone, String code);

    SessionIssueResult refresh(String refreshTokenId);

    void logout(String sessionId, String refreshTokenId);
}
