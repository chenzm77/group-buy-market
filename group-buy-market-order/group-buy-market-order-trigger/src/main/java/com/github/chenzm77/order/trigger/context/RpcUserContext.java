package com.github.chenzm77.order.trigger.context;

import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import org.apache.dubbo.rpc.RpcContext;
import org.springframework.stereotype.Component;

@Component
public class RpcUserContext {

    public static final String USER_ID = "x-gbm-user-id";
    public static final String PHONE = "x-gbm-phone";
    public static final String ROLE = "x-gbm-role";
    public static final String SESSION_ID = "x-gbm-session-id";

    public Long getUserId() {
        String value = getAttachment(USER_ID);
        return value == null || value.isEmpty() ? null : Long.valueOf(value);
    }

    public Long getUserIdRequired() {
        Long userId = getUserId();
        if (userId == null)
            throw new AppException(
                    ResponseCode.INVALID_PARAMETER.getCode(),
                    ResponseCode.INVALID_PARAMETER.getInfo(),
                    ResponseCode.INVALID_PARAMETER.getCategory());
        return userId;
    }

    public void requireAdmin() {
        getUserIdRequired();
        if (!"ADMIN".equals(getRole())) {
            var denied = ResponseCode.ORDER_ACCESS_DENIED;
            throw new AppException(denied.getCode(), denied.getInfo(), denied.getCategory());
        }
    }

    public String getRole() {
        return getAttachment(ROLE);
    }

    public String getPhone() {
        return getAttachment(PHONE);
    }

    private String getAttachment(String key) {
        return RpcContext.getServerAttachment().getAttachment(key);
    }
}
