package com.github.chenzm77.auth.trigger.context;

import com.github.chenzm77.auth.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import org.apache.dubbo.rpc.RpcContext;
import org.springframework.stereotype.Component;

/**
 * 从 Dubbo RpcContext attachment 读取 Gateway 透传的上下文。
 * 替换旧的 RpcContextCookieReader，不再解析 Cookie。
 */
@Component
public class RpcAuthContext {

    public static final String USER_ID = "x-gbm-user-id";
    public static final String PHONE = "x-gbm-phone";
    public static final String ROLE = "x-gbm-role";
    public static final String SESSION_ID = "x-gbm-session-id";
    public static final String TRACE_ID = "x-gbm-trace-id";
    public static final String REQUEST_ID = "x-gbm-request-id";
    public static final String SOURCE = "x-gbm-source";
    public static final String REFRESH_TOKEN = "x-gbm-refresh-token";

    public String getSessionId() {
        return getAttachment(SESSION_ID);
    }

    public String getSessionIdRequired() {
        String value = getSessionId();
        if (value == null || value.isEmpty()) {
            throw new AppException(
                    ResponseCode.SESSION_EXPIRED.getCode(),
                    ResponseCode.SESSION_EXPIRED.getInfo(),
                    ResponseCode.SESSION_EXPIRED.getCategory());
        }
        return value;
    }

    public String getRefreshToken() {
        return getAttachment(REFRESH_TOKEN);
    }

    public String getRefreshTokenRequired() {
        String value = getRefreshToken();
        if (value == null || value.isEmpty()) {
            throw new AppException(
                    ResponseCode.REFRESH_TOKEN_INVALID.getCode(),
                    ResponseCode.REFRESH_TOKEN_INVALID.getInfo(),
                    ResponseCode.REFRESH_TOKEN_INVALID.getCategory());
        }
        return value;
    }

    public Long getUserId() {
        String value = getAttachment(USER_ID);
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException e) {
            throw new AppException(
                    ResponseCode.RPC_CONTEXT_ERROR.getCode(),
                    ResponseCode.RPC_CONTEXT_ERROR.getInfo(),
                    ResponseCode.RPC_CONTEXT_ERROR.getCategory());
        }
    }

    public Long getUserIdRequired() {
        Long userId = getUserId();
        if (userId == null) {
            throw new AppException(
                    ResponseCode.UNAUTHORIZED.getCode(),
                    ResponseCode.UNAUTHORIZED.getInfo(),
                    ResponseCode.UNAUTHORIZED.getCategory());
        }
        return userId;
    }

    public String getPhone() {
        return getAttachment(PHONE);
    }

    public String getRole() {
        return getAttachment(ROLE);
    }

    public String getTraceId() {
        return getAttachment(TRACE_ID);
    }

    public String getRequestId() {
        return getAttachment(REQUEST_ID);
    }

    public String getSource() {
        return getAttachment(SOURCE);
    }

    private String getAttachment(String key) {
        return RpcContext.getServerAttachment().getAttachment(key);
    }
}
