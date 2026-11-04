package com.github.chenzm77.auth.trigger.rpc;

import com.github.chenzm77.auth.api.IAuthService;
import com.github.chenzm77.auth.api.dto.AuthTokenIssueResultDTO;
import com.github.chenzm77.auth.api.dto.PhoneCodeAuthRequestDTO;
import com.github.chenzm77.auth.api.dto.SendVerifyCodeRequestDTO;
import com.github.chenzm77.auth.app.session.AuthApplicationService;
import com.github.chenzm77.auth.trigger.context.RpcAuthContext;
import jakarta.annotation.Resource;
import org.apache.dubbo.config.annotation.DubboService;

/**
 * Auth v2.0 RPC 实现。
 * login 内部自动注册用户，refresh/logout 从 RpcAuthContext 取上下文。
 * 不写 Cookie，不返回 Set-Cookie attachment。
 */
@DubboService(version = "1.0.0")
public class AuthServiceRpc implements IAuthService {

    @Resource
    private AuthApplicationService authApplicationService;

    @Resource
    private RpcAuthContext rpcAuthContext;

    @Override
    public void sendVerifyCode(SendVerifyCodeRequestDTO request) {
        authApplicationService.sendVerifyCode(request.getPhone());
    }

    @Override
    public AuthTokenIssueResultDTO login(PhoneCodeAuthRequestDTO request) {
        return AuthRpcAssembler.toResponse(authApplicationService.login(request.getPhone(), request.getCode()));
    }

    @Override
    public AuthTokenIssueResultDTO refresh() {
        String refreshToken = rpcAuthContext.getRefreshTokenRequired();
        return AuthRpcAssembler.toResponse(authApplicationService.refresh(refreshToken));
    }

    @Override
    public void logout() {
        String sessionId = rpcAuthContext.getSessionId();
        String refreshToken = rpcAuthContext.getRefreshToken();
        authApplicationService.logout(sessionId, refreshToken);
    }
}
