package com.github.chenzm77.user.trigger.context;

import com.github.chenzm77.user.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import org.apache.dubbo.rpc.RpcContext;
import org.springframework.stereotype.Component;

/**
 * 从 Dubbo RpcContext attachment 中读取当前登录用户上下文。
 * 仅允许 trigger 层调用，app/domain 层不应直接依赖此类。
 */
@Component
public class RpcUserContext {

    public static final String USER_ID = "x-gbm-user-id";
    public static final String PHONE = "x-gbm-phone";
    public static final String ROLE = "x-gbm-role";
    public static final String SESSION_ID = "x-gbm-session-id";
    public static final String TRACE_ID = "x-gbm-trace-id";
    public static final String REQUEST_ID = "x-gbm-request-id";
    public static final String SOURCE = "x-gbm-source";
    public static final String REFRESH_TOKEN = "x-gbm-refresh-token";

    /** 获取当前用户ID，没有则返回 null */
    public Long getUserId() {
        String value = getAttachment(USER_ID);
        return value == null || value.isEmpty() ? null : Long.valueOf(value);
    }

    /** 获取当前用户ID，没有则抛 SESSION_EXPIRED */
    public Long getUserIdRequired() {
        Long userId = getUserId();
        if (userId == null) {
            throw new AppException(
                    ResponseCode.SESSION_EXPIRED.getCode(),
                    ResponseCode.SESSION_EXPIRED.getInfo(),
                    ResponseCode.SESSION_EXPIRED.getCategory());
        }
        return userId;
    }

    public String getPhone() {
        return getAttachment(PHONE);
    }

    public String getRole() {
        return getAttachment(ROLE);
    }

    public String getSessionId() {
        return getAttachment(SESSION_ID);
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

    public String getRefreshToken() {
        return getAttachment(REFRESH_TOKEN);
    }

    public boolean isAdmin() {
        return "ADMIN".equals(getRole());
    }

    private String getAttachment(String key) {
        return RpcContext.getServerAttachment().getAttachment(key);
    }
}
