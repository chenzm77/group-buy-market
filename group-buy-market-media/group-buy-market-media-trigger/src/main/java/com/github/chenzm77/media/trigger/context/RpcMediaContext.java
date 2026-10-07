package com.github.chenzm77.media.trigger.context;

import com.github.chenzm77.media.types.enums.ResponseCode;
import com.github.chenzm77.media.types.exception.AppException;
import org.apache.dubbo.rpc.RpcContext;
import org.springframework.stereotype.Component;

@Component
public class RpcMediaContext {
    public static final String USER_ID = "x-gbm-user-id";

    public Long getUserIdRequired() {
        String value = RpcContext.getServerAttachment().getAttachment(USER_ID);
        if (value == null || value.isEmpty()) {
            throw new AppException(ResponseCode.UNAUTHORIZED);
        }
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException e) {
            throw new AppException(ResponseCode.RPC_CONTEXT_ERROR);
        }
    }
}