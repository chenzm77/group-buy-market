package com.github.chenzm77.order.trigger.rpc;

import com.github.chenzm77.common.enums.ErrorCategory;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.order.api.dto.QueryOrderRequestDTO;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.trigger.context.RpcUserContext;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderServiceRpcQueryAuthorizationTest {
    @Test
    void queryUsesTrustedRpcContextRatherThanFrontendIdentity() {
        OrderApplicationService application = mock(OrderApplicationService.class);
        RpcUserContext users = mock(RpcUserContext.class);
        when(users.getUserIdRequired()).thenReturn(7L);
        Order dto = Order.builder().id(9001L).build();
        when(application.queryOrder(9001L, 7L)).thenReturn(dto);
        OrderServiceRpc rpc = rpc(application, users);
        assertEquals(OrderRpcAssembler.toOrderDTOWithItems(dto), rpc.queryOrder(new QueryOrderRequestDTO(9001L)));
        verify(application).queryOrder(9001L, 7L);
    }

    @Test
    void missingIdentityStopsBeforeApplicationQuery() {
        OrderApplicationService application = mock(OrderApplicationService.class);
        RpcUserContext users = mock(RpcUserContext.class);
        when(users.getUserIdRequired()).thenThrow(new AppException("401", "未登录", ErrorCategory.UNAUTHENTICATED));
        assertThrows(AppException.class, () -> rpc(application, users).queryOrder(new QueryOrderRequestDTO(9001L)));
        verifyNoInteractions(application);
    }

    private OrderServiceRpc rpc(OrderApplicationService application, RpcUserContext users) {
        OrderServiceRpc rpc = new OrderServiceRpc();
        ReflectionTestUtils.setField(rpc, "orderApplicationService", application);
        ReflectionTestUtils.setField(rpc, "rpcUserContext", users);
        return rpc;
    }
}
