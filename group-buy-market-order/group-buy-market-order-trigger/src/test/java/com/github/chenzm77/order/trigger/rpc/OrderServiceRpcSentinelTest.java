package com.github.chenzm77.order.trigger.rpc;

import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.order.api.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.app.model.result.CreateOrderResult;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.trigger.context.RpcUserContext;
import com.github.chenzm77.order.trigger.observability.OrderCreationMetrics;
import com.github.chenzm77.order.types.enums.ResponseCode;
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
    private final OrderCreationMetrics metrics = mock(OrderCreationMetrics.class);
    private final CreateOrderCommandDTO request = new CreateOrderCommandDTO();
    private OrderServiceRpc rpc;

    @BeforeEach
    void setUp() {
        FlowRuleManager.loadRules(List.of());
        rpc = new OrderServiceRpc();
        ReflectionTestUtils.setField(rpc, "orderApplicationService", application);
        ReflectionTestUtils.setField(rpc, "rpcUserContext", users);
        ReflectionTestUtils.setField(rpc, "orderCreationMetrics", metrics);
        when(users.getUserIdRequired()).thenReturn(7L);
    }

    @AfterEach
    void clearRules() {
        FlowRuleManager.loadRules(List.of());
    }

    @Test
    void allowedRequestReachesApplicationUnchanged() {
        CreateOrderResult response = mock(CreateOrderResult.class);
        when(application.createOrder(OrderRpcAssembler.toCreateCommand(request), 7L)).thenReturn(response);
        assertEquals(OrderRpcAssembler.toCreateResponse(response), rpc.createOrder(request));
        verify(application).createOrder(OrderRpcAssembler.toCreateCommand(request), 7L);
        verify(metrics).requestStarted();
        verify(metrics).requestFinished(doubleThat(seconds -> seconds >= 0));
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
        verify(metrics).requestStarted();
        verify(metrics).requestFinished(doubleThat(seconds -> seconds >= 0));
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
        CreateOrderResult response = mock(CreateOrderResult.class);
        when(application.createOrder(OrderRpcAssembler.toCreateCommand(request), 7L)).thenThrow(original).thenReturn(response);

        assertSame(original, assertThrows(AppException.class, () -> rpc.createOrder(request)));
        assertEquals(OrderRpcAssembler.toCreateResponse(response), rpc.createOrder(request));
        verify(metrics, times(2)).requestStarted();
        verify(metrics, times(2)).requestFinished(doubleThat(seconds -> seconds >= 0));
    }

    @Test
    void identityFailureStillFinishesMetricsAndKeepsOriginalException() {
        AppException original = new AppException("401", "未登录",
                com.github.chenzm77.common.enums.ErrorCategory.UNAUTHENTICATED);
        when(users.getUserIdRequired()).thenThrow(original);

        assertSame(original, assertThrows(AppException.class, () -> rpc.createOrder(request)));

        verifyNoInteractions(application);
        verify(metrics).requestStarted();
        verify(metrics).requestFinished(doubleThat(seconds -> seconds >= 0));
    }
}
