package com.github.chenzm77.auth.api;

import com.github.chenzm77.common.exception.AppException;

import com.github.chenzm77.auth.api.dto.AuthTokenIssueResultDTO;
import com.github.chenzm77.auth.api.dto.PhoneCodeAuthRequestDTO;
import com.github.chenzm77.auth.api.dto.SendVerifyCodeRequestDTO;

/** Auth v2.0 RPC 契约。login 内部自动注册用户，refresh/logout 从 RpcContext 取上下文。 */
public interface IAuthService {

    void sendVerifyCode(SendVerifyCodeRequestDTO request) throws AppException;

    AuthTokenIssueResultDTO login(PhoneCodeAuthRequestDTO request) throws AppException;

    AuthTokenIssueResultDTO refresh() throws AppException;

    void logout() throws AppException;
}
