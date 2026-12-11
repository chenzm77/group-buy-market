package com.github.chenzm77.refund.trigger.rpc;

import com.github.chenzm77.common.enums.ErrorCategory;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.order.api.IOrderService;
import com.github.chenzm77.order.api.dto.RefundOrderSnapshotDTO;
import com.github.chenzm77.refund.infrastructure.adapter.acl.OrderProviderImpl;
import org.apache.dubbo.rpc.RpcContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RefundOrderAclTest {
    private final IOrderService orders = mock(IOrderService.class);
    private final OrderProviderImpl provider = new OrderProviderImpl(() -> orders);

    @AfterEach
    void clearIdentity() { RpcContext.getClientAttachment().clearAttachments(); }

    @Test
    void forwardsTrustedIdentityForOwnershipReadAndRestoresClientContext() {
        RpcContext.getClientAttachment().setAttachment("x-gbm-user-id", "previous");
        when(orders.queryRefundOrder(20L)).thenAnswer(call -> {
            assertEquals("10", RpcContext.getClientAttachment().getAttachment("x-gbm-user-id"));
            return RefundOrderSnapshotDTO.builder().userId(10L).build();
        });
        provider.getOwnedOrder(20L, 10L);
        assertEquals("previous", RpcContext.getClientAttachment().getAttachment("x-gbm-user-id"));
    }

    @Test
    void exceptionIsNotTranslatedAndTemporaryIdentityDoesNotLeak() {
        AppException denied = new AppException("1003", "无权访问", ErrorCategory.FORBIDDEN);
        when(orders.queryRefundOrder(20L)).thenThrow(denied);
        assertSame(denied, assertThrows(AppException.class, () -> provider.getOwnedOrder(20L, 10L)));
        assertNull(RpcContext.getClientAttachment().getAttachment("x-gbm-user-id"));
    }
}
