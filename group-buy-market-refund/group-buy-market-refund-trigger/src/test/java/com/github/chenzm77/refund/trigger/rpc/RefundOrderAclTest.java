package com.github.chenzm77.refund.trigger.rpc;

import com.github.chenzm77.common.enums.ErrorCategory;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.order.api.v1_0_0.IOrderService;
import com.github.chenzm77.order.api.v1_0_0.dto.OrderDTO;
import com.github.chenzm77.refund.infrastructure.adapter.acl.OrderProviderImpl;
import org.apache.dubbo.rpc.RpcContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RefundOrderAclTest {
    private final IOrderService orders = mock(IOrderService.class);
    private final OrderProviderImpl provider = new OrderProviderImpl();

    RefundOrderAclTest() { ReflectionTestUtils.setField(provider, "orderService", orders); }

    @AfterEach
    void clearIdentity() { RpcContext.getClientAttachment().clearAttachments(); }

    @Test
    void forwardsTrustedIdentityForOwnershipReadAndRestoresClientContext() {
        RpcContext.getClientAttachment().setAttachment("x-gbm-user-id", "previous");
        when(orders.queryOrder(any())).thenAnswer(call -> {
            assertEquals("10", RpcContext.getClientAttachment().getAttachment("x-gbm-user-id"));
            return OrderDTO.builder().userId(10L).build();
        });
        provider.assertOrderOwner(20L, 10L);
        assertEquals("previous", RpcContext.getClientAttachment().getAttachment("x-gbm-user-id"));
    }

    @Test
    void exceptionIsNotTranslatedAndTemporaryIdentityDoesNotLeak() {
        AppException denied = new AppException("1003", "无权访问", ErrorCategory.FORBIDDEN);
        when(orders.queryOrder(any())).thenThrow(denied);
        assertSame(denied, assertThrows(AppException.class, () -> provider.assertOrderOwner(20L, 10L)));
        assertNull(RpcContext.getClientAttachment().getAttachment("x-gbm-user-id"));
    }
}
