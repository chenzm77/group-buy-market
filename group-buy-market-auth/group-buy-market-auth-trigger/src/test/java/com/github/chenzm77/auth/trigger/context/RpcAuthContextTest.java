package com.github.chenzm77.auth.trigger.context;

import com.github.chenzm77.auth.types.enums.ResponseCode;
import com.github.chenzm77.auth.types.exception.AppException;
import org.apache.dubbo.rpc.RpcContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RpcAuthContextTest {

    private final RpcAuthContext rpcAuthContext = new RpcAuthContext();

    @AfterEach
    void clearRpcContext() {
        RpcContext.removeContext();
        RpcContext.removeServerContext();
    }

    @Test
    void readsGatewayAttachmentFromRequestContext() {
        RpcContext.getContext().setAttachment(RpcAuthContext.USER_ID, "42");
        RpcContext.getServerContext().setAttachment(RpcAuthContext.USER_ID, "99");

        assertEquals(Long.valueOf(42L), rpcAuthContext.getUserIdRequired());
    }

    @Test
    void rejectsMalformedUserIdAsContextError() {
        RpcContext.getContext().setAttachment(RpcAuthContext.USER_ID, "invalid");

        AppException exception = assertThrows(AppException.class, rpcAuthContext::getUserId);

        assertEquals(ResponseCode.RPC_CONTEXT_ERROR.getCode(), exception.getCode());
        assertEquals(ResponseCode.RPC_CONTEXT_ERROR.getCategory(), exception.getCategory());
    }
}