package com.github.chenzm77.order.trigger.rpc;

import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import com.github.chenzm77.order.api.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.api.dto.CreateOrderResponseDTO;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.trigger.context.RpcUserContext;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderServiceRpcSentinelTest {
    private final OrderApplicationService application = mock(OrderApplicationService.class);
    private final RpcUserContext users = mock(RpcUserContext.class);
    private final CreateOrderCommandDTO request = new CreateOrderCommandDTO();
    private OrderServiceRpc rpc;

    @BeforeEach
    void setUp() {
        FlowRuleManager.loadRules(List.of());
        rpc = new OrderServiceRpc();
        ReflectionTestUtils.setField(rpc, "orderApplicationService", application);
        ReflectionTestUtils.setField(rpc, "rpcUserContext", users);
        when(users.getUserIdRequired()).thenReturn(7L);
    }

    @AfterEach
    void clearRules() {
        FlowRuleManager.loadRules(List.of());
    }

    @Test
    void allowedRequestReachesApplicationUnchanged() {
        CreateOrderResponseDTO response = mock(CreateOrderResponseDTO.class);
        when(application.createOrder(request, 7L)).thenReturn(response);
        assertSame(response, rpc.createOrder(request));
        verify(application).createOrder(request, 7L);
    }

    @Test
    void blockedRequestNeverEntersTcc() {
        FlowRule rule = new FlowRule(OrderServiceRpc.CREATE_ORDER_RESOURCE);
        rule.setGrade(RuleConstant.FLOW_GRADE_QPS);
        rule.setCount(0);
        FlowRuleManager.loadRules(List.of(rule));

        AppException failure = assertThrows(AppException.class, () -> rpc.createOrder(request));
        assertEquals(ResponseCode.ORDER_CREATION_RATE_LIMITED.getCode(), failure.getCode());
        assertEquals(ResponseCode.ORDER_CREATION_RATE_LIMITED.getCategory(), failure.getCategory());
        verifyNoInteractions(application);
    }

    @Test
    void businessFailureReleasesEntryAndKeepsOriginalException() {
        FlowRule rule = new FlowRule(OrderServiceRpc.CREATE_ORDER_RESOURCE);
        rule.setGrade(RuleConstant.FLOW_GRADE_THREAD);
        rule.setCount(1);
        FlowRuleManager.loadRules(List.of(rule));
        AppException original = new AppException(
                ResponseCode.STOCK_INSUFFICIENT.getCode(),
                ResponseCode.STOCK_INSUFFICIENT.getInfo(),
                ResponseCode.STOCK_INSUFFICIENT.getCategory());
        CreateOrderResponseDTO response = mock(CreateOrderResponseDTO.class);
        when(application.createOrder(request, 7L)).thenThrow(original).thenReturn(response);

        assertSame(original, assertThrows(AppException.class, () -> rpc.createOrder(request)));
        assertSame(response, rpc.createOrder(request));
    }
}
