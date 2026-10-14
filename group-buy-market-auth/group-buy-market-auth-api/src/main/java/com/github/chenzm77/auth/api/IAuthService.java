package com.github.chenzm77.auth.api;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayHttpMethod;

import com.github.chenzm77.auth.api.dto.AuthTokenIssueResultDTO;
import com.github.chenzm77.auth.api.dto.PhoneCodeAuthRequestDTO;
import com.github.chenzm77.auth.api.dto.SendVerifyCodeRequestDTO;

/** Auth v2.0 RPC 契约。login 内部自动注册用户，refresh/logout 从 RpcContext 取上下文。 */
public interface IAuthService {

    @GatewayApi(path = "/api/auth/verify-code", method = GatewayHttpMethod.POST, access = GatewayAccess.PUBLIC)
    void sendVerifyCode(SendVerifyCodeRequestDTO request) throws AppException;

    @GatewayApi(path = "/api/auth/login", method = GatewayHttpMethod.POST, access = GatewayAccess.PUBLIC)
    AuthTokenIssueResultDTO login(PhoneCodeAuthRequestDTO request) throws AppException;

    @GatewayApi(path = "/api/auth/refresh", method = GatewayHttpMethod.POST, access = GatewayAccess.PUBLIC)
    AuthTokenIssueResultDTO refresh() throws AppException;

    @GatewayApi(path = "/api/auth/logout", method = GatewayHttpMethod.POST, access = GatewayAccess.PUBLIC)
    void logout() throws AppException;
}
