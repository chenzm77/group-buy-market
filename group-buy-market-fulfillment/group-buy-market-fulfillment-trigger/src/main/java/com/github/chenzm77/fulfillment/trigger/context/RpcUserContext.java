package com.github.chenzm77.fulfillment.trigger.context;

import com.github.chenzm77.fulfillment.types.enums.ResponseCode;
import com.github.chenzm77.fulfillment.types.exception.AppException;
import org.apache.dubbo.rpc.RpcContext;
import org.springframework.stereotype.Component;

@Component
public class RpcUserContext {

    public static final String USER_ID = "x-gbm-user-id";

    public Long getUserId() {
        String value = getAttachment(USER_ID);
        return value == null || value.isEmpty() ? null : Long.valueOf(value);
    }

    public Long getUserIdRequired() {
        Long userId = getUserId();
        if (userId == null) throw new AppException(ResponseCode.INVALID_PARAMETER);
        return userId;
    }

    private String getAttachment(String key) {
        String value = RpcContext.getServerContext().getAttachment(key);
        if (value == null || value.isEmpty()) value = RpcContext.getContext().getAttachment(key);
        return value;
    }
}
