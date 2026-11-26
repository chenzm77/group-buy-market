package com.github.chenzm77.auth.trigger.rpc;

import com.github.chenzm77.auth.api.IAuthService;
import com.github.chenzm77.auth.api.dto.AuthTokenIssueResultDTO;
import com.github.chenzm77.auth.api.dto.PhoneCodeAuthRequestDTO;
import com.github.chenzm77.auth.api.dto.SendVerifyCodeRequestDTO;
import com.github.chenzm77.auth.app.session.AuthApplicationService;
import com.github.chenzm77.auth.trigger.Application;
import com.github.chenzm77.auth.trigger.context.RpcAuthContext;
import com.github.chenzm77.auth.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import jakarta.annotation.Resource;
import org.apache.dubbo.config.annotation.DubboService;

/**
 * Auth RPC 实现。
 * login 内部自动注册用户，refresh/logout 从 RpcAuthContext 取上下文。
 * 不写 Cookie，不返回 Set-Cookie attachment。
 */
@DubboService(version = Application.SERVICE_VERSION)
public class AuthServiceRpc implements IAuthService {

    @Resource
    private AuthApplicationService authApplicationService;

    @Resource
    private RpcAuthContext rpcAuthContext;

    @Override
    public void sendVerifyCode(SendVerifyCodeRequestDTO request) {
        authApplicationService.sendVerifyCode(request);
    }

    @Override
    public AuthTokenIssueResultDTO login(PhoneCodeAuthRequestDTO request) {
        return authApplicationService.login(request);
    }

    @Override
    public AuthTokenIssueResultDTO refresh() {
        String refreshToken = rpcAuthContext.getRefreshTokenRequired();
        return authApplicationService.refresh(refreshToken);
    }

    @Override
    public void logout() {
        String sessionId = rpcAuthContext.getSessionId();
        String refreshToken = rpcAuthContext.getRefreshToken();
        authApplicationService.logout(sessionId, refreshToken);
    }

    @Override
    public void recordAccountBan(Long userId) {
        rpcAuthContext.getUserIdRequired();
        if (!"ADMIN".equals(rpcAuthContext.getRole())) {
            throw new AppException(ResponseCode.ADMIN_REQUIRED.getCode(),
                    ResponseCode.ADMIN_REQUIRED.getInfo(), ResponseCode.ADMIN_REQUIRED.getCategory());
        }
        authApplicationService.recordAccountBan(userId);
    }
}
