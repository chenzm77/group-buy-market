package com.github.chenzm77.auth.api;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayPlugin;
import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayHttpMethod;

import com.github.chenzm77.auth.api.dto.AuthTokenIssueResultDTO;
import com.github.chenzm77.auth.api.dto.PhoneCodeAuthRequestDTO;
import com.github.chenzm77.auth.api.dto.SendVerifyCodeRequestDTO;

/** Auth RPC 契约。login 内部自动注册用户，refresh/logout 从 RpcContext 取上下文。 */
public interface IAuthService {

    @GatewayApi(path = "/api/auth/verify-code", method = GatewayHttpMethod.POST, access = GatewayAccess.PUBLIC,
            beforeInvoke = {@GatewayPlugin(name = "rate-limit.v1", config = "{\"name\":\"sms\",\"subject\":\"phone\",\"algorithm\":\"cooldown\",\"windowMs\":60000,\"limit\":1}")})
    void sendVerifyCode(SendVerifyCodeRequestDTO request) throws AppException;

    @GatewayApi(path = "/api/auth/login", method = GatewayHttpMethod.POST, access = GatewayAccess.PUBLIC,
            responseAdapter = "issue-auth-cookies.v1",
            beforeInvoke = {@GatewayPlugin(name = "rate-limit.v1", config = "{\"name\":\"login\",\"subject\":\"phone\",\"algorithm\":\"sliding-window\",\"windowMs\":60000,\"limit\":5}")},
            responsePlugins = {@GatewayPlugin(name = "set-response-headers.v1", config = "{\"set\":{\"Cache-Control\":\"no-store\"}}")})
    AuthTokenIssueResultDTO login(PhoneCodeAuthRequestDTO request) throws AppException;

    @GatewayApi(path = "/api/auth/refresh", method = GatewayHttpMethod.POST, access = GatewayAccess.PUBLIC,
            responseAdapter = "issue-auth-cookies.v1",
            beforeInvoke = {@GatewayPlugin(name = "attach-cookie-credentials.v1", config = "{\"required\":[\"refreshToken\"]}")},
            responsePlugins = {@GatewayPlugin(name = "set-response-headers.v1", config = "{\"set\":{\"Cache-Control\":\"no-store\"}}")})
    AuthTokenIssueResultDTO refresh() throws AppException;

    @GatewayApi(path = "/api/auth/logout", method = GatewayHttpMethod.POST, access = GatewayAccess.PUBLIC,
            responseAdapter = "clear-auth-cookies.v1",
            beforeInvoke = {@GatewayPlugin(name = "attach-cookie-credentials.v1", config = "{\"optional\":[\"refreshToken\",\"sessionId\"]}")},
            responsePlugins = {@GatewayPlugin(name = "set-response-headers.v1", config = "{\"set\":{\"Cache-Control\":\"no-store\"}}")})
    void logout() throws AppException;

    /** User 已持久化封禁后，同步更新网关使用的封禁标记。 */
    void recordAccountBan(Long userId) throws AppException;
}
