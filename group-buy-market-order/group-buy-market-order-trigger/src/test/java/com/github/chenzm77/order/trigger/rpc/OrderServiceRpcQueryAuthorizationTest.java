package com.github.chenzm77.order.trigger.rpc;

import com.github.chenzm77.common.enums.ErrorCategory;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.order.api.dto.OrderDTO;
import com.github.chenzm77.order.api.dto.ListFailedSystemRefundsRequestDTO;
import com.github.chenzm77.order.api.dto.RetrySystemRefundCommandDTO;
import com.github.chenzm77.order.api.dto.QueryOrderRequestDTO;
import com.github.chenzm77.order.app.service.OrderApplicationService;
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
        OrderDTO dto = new OrderDTO();
        when(application.queryOrder(new QueryOrderRequestDTO(9001L), 7L)).thenReturn(dto);
        OrderServiceRpc rpc = rpc(application, users);
        assertSame(dto, rpc.queryOrder(new QueryOrderRequestDTO(9001L)));
        verify(application).queryOrder(new QueryOrderRequestDTO(9001L), 7L);
    }

    @Test
    void missingIdentityStopsBeforeApplicationQuery() {
        OrderApplicationService application = mock(OrderApplicationService.class);
        RpcUserContext users = mock(RpcUserContext.class);
        when(users.getUserIdRequired()).thenThrow(new AppException("401", "未登录", ErrorCategory.UNAUTHENTICATED));
        assertThrows(AppException.class, () -> rpc(application, users).queryOrder(new QueryOrderRequestDTO(9001L)));
        verifyNoInteractions(application);
    }

    @Test
    void systemRefundAdministrationRejectsNonAdminRpcCallers() {
        OrderApplicationService application = mock(OrderApplicationService.class);
        RpcUserContext users = spy(new RpcUserContext());
        doReturn(7L).when(users).getUserIdRequired();
        doReturn("USER").when(users).getRole();
        OrderServiceRpc rpc = rpc(application, users);

        assertThrows(AppException.class, () -> rpc.listFailedSystemRefunds(new ListFailedSystemRefundsRequestDTO()));
        assertThrows(AppException.class, () -> rpc.retrySystemRefund(new RetrySystemRefundCommandDTO(1L, 1L)));
        verifyNoInteractions(application);
    }

    private OrderServiceRpc rpc(OrderApplicationService application, RpcUserContext users) {
        OrderServiceRpc rpc = new OrderServiceRpc();
        ReflectionTestUtils.setField(rpc, "orderApplicationService", application);
        ReflectionTestUtils.setField(rpc, "rpcUserContext", users);
        return rpc;
    }
}
