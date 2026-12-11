package com.github.chenzm77.order.app.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.order.api.dto.QueryOrderRequestDTO;
import com.github.chenzm77.order.app.integration.inbound.command.CancelUnpaidOrderCommandMessage;
import com.github.chenzm77.order.app.integration.inbound.event.PaymentSucceededEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.RefundSucceededEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.TeamClosedEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.TeamSucceededEventMessage;
import com.github.chenzm77.order.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.model.valueobject.OrderStateTransition;
import com.github.chenzm77.order.domain.order.service.OrderDomainService;
import com.github.chenzm77.order.types.common.Constants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * O2/O3 App 侧单测：仅首次状态变化（changed=true）才写下游 Outbox；
 * 幂等 no-op 不重复写；CancelUnpaidOrder 校验 deadlineAt/expectedStatus。
 */
@ExtendWith(MockitoExtension.class)
class OrderApplicationServiceTest {

    @Mock private OrderDomainService orderDomainService;
    @Mock private IntegrationMessagePublisher messagePublisher;
    @Mock private PlatformTransactionManager transactionManager;
    private OrderApplicationService service;

    @BeforeEach
    void setUp() throws Exception {
        service = new OrderApplicationService();
        inject(service, "orderDomainService", orderDomainService);
        inject(service, "messagePublisher", messagePublisher);
        inject(service, "transactionManager", transactionManager);
    }

    @Test
    void teamSuccessCommitsEachOrderAndContinuesAfterOneItemFails() {
        when(transactionManager.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        when(orderDomainService.handleGroupSuccessForOrder(1L)).thenThrow(new IllegalStateException("failed item"));
        when(orderDomainService.handleGroupSuccessForOrder(2L)).thenReturn(OrderStateTransition.noChange(groupOrder(Constants.OrderStatus.WAIT_SHIP)));
        when(orderDomainService.handleGroupSuccessForOrder(3L)).thenReturn(OrderStateTransition.noChange(groupOrder(Constants.OrderStatus.WAIT_SHIP)));

        TeamSucceededEventMessage message = TeamSucceededEventMessage.builder()
                .teamId(10L).orderIds(Arrays.asList(1L, 2L, null, 2L, 3L)).build();
        assertThrows(RuntimeException.class, () -> service.handleTeamSucceeded(message));

        verify(orderDomainService).handleGroupSuccessForOrder(1L);
        verify(orderDomainService).handleGroupSuccessForOrder(2L);
        verify(orderDomainService).handleGroupSuccessForOrder(3L);
        verify(transactionManager, times(2)).commit(any());
        verify(transactionManager).rollback(any());
        verifyNoInteractions(messagePublisher);
    }

    @Test
    void teamClosedRequiresOrderIdsBeforeChangingAnyOrder() {
        TeamClosedEventMessage message = TeamClosedEventMessage.builder()
                .build();

        assertThrows(IllegalArgumentException.class, () -> service.handleTeamClosed(message));

        verifyNoInteractions(orderDomainService, transactionManager, messagePublisher);
    }

    @Test
    void teamClosedKeepsProcessingRefundsAfterCancellationFails() {
        when(transactionManager.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        when(orderDomainService.getOrderForUpdate(1L)).thenReturn(groupOrder(Constants.OrderStatus.CREATED));
        when(orderDomainService.getOrderForUpdate(2L)).thenReturn(groupOrder(Constants.OrderStatus.WAIT_GROUP));
        when(orderDomainService.handleTeamTimeout(1L)).thenThrow(new IllegalStateException("failed cancel"));
        when(orderDomainService.handleTeamTimeout(2L)).thenReturn(OrderStateTransition.noChange(groupOrder(Constants.OrderStatus.REFUNDING)));
        TeamClosedEventMessage message = TeamClosedEventMessage.builder()
                .teamId(10L).orderIds(Arrays.asList(1L, null, 1L, 2L, 2L)).build();

        assertThrows(RuntimeException.class, () -> service.handleTeamClosed(message));

        verify(orderDomainService).handleTeamTimeout(1L);
        verify(orderDomainService).handleTeamTimeout(2L);
        verify(transactionManager).commit(any());
        verify(transactionManager).rollback(any());
        verifyNoInteractions(messagePublisher);
    }

    @Test
    void teamSuccessRequiresOrderIdsBeforeOpeningTransactions() {
        assertThrows(IllegalArgumentException.class,
                () -> service.handleTeamSucceeded(new TeamSucceededEventMessage()));
        verifyNoInteractions(orderDomainService, transactionManager, messagePublisher);
    }

    private void inject(Object target, String fieldName, Object value) throws Exception {
        java.lang.reflect.Field f = OrderApplicationService.class.getDeclaredField(fieldName);
        f.setAccessible(true);
        f.set(target, value);
    }

    private Order normalOrder(String status) {
        Order o = Order.create("req-1", 1L, Constants.OrderType.NORMAL, 100L, 200L,
                null, null, null, 1, 1000L, 1L);
        o.setId(1L);
        o.setUserCouponId(5L);
        o.setStatus(status);
        return o;
    }

    private Order groupOrder(String status) {
        Order o = Order.create("req-2", 1L, Constants.OrderType.GROUP_BUY, 100L, 200L, 300L,
                10L, 20L, 1, 1000L, 1L);
        o.setId(2L);
        o.setUserCouponId(null);
        o.setStatus(status);
        return o;
    }

    @Test
    void queryOrderDelegatesOwnershipCheckToDomainAndDoesNotPublishMessages() {
        Order owned = normalOrder(Constants.OrderStatus.CREATED);
        when(orderDomainService.getUserOrder(1L, 1L)).thenReturn(owned);
        assertEquals(Long.valueOf(1L), service.queryOrder(new QueryOrderRequestDTO(1L), 1L).getOrderId());
        verify(orderDomainService).getUserOrder(1L, 1L);
        verify(orderDomainService, never()).getOrder(anyLong());
        verifyNoInteractions(messagePublisher);
    }

    // ===== 支付成功：changed 才写一组 Outbox =====

    @Test
    void handlePaymentSuccess_changed_writesOneSetOfOutbox() {
        Order waitShip = normalOrder(Constants.OrderStatus.WAIT_SHIP);
        when(orderDomainService.handlePaymentSuccess(1L)).thenReturn(OrderStateTransition.changed(waitShip));
        when(orderDomainService.getOrder(1L)).thenReturn(waitShip);
        when(orderDomainService.getOrderForUpdate(1L)).thenReturn(normalOrder(Constants.OrderStatus.CREATED));

        service.handlePaymentSuccess(PaymentSucceededEventMessage.builder().orderId(1L).paidAt(1786000000000L).build());

        // ConfirmInventory + CreateFulfillment + OrderReadyToShip + UseCoupon
        verify(messagePublisher).publish(eq(Constants.MqTopic.INVENTORY_COMMAND),
                eq(Constants.MqTag.CONFIRM_INVENTORY), any(), anyString(), eq("ConfirmInventory:1"), isNull());
        verify(messagePublisher).publish(eq(Constants.MqTopic.FULFILLMENT_COMMAND),
                eq(Constants.MqTag.CREATE_FULFILLMENT), any(), anyString(), eq("CreateFulfillment:1"), isNull());
        verify(messagePublisher).publish(eq(Constants.MqTopic.ORDER_EVENT),
                eq(Constants.MqTag.ORDER_READY_TO_SHIP), any(), anyString(), eq("OrderReadyToShip:1"), isNull());
        verify(messagePublisher).publish(eq(Constants.MqTopic.MARKETING_COMMAND),
                eq(Constants.MqTag.USE_COUPON), any(), anyString(), eq("UseCoupon:1"), isNull());
    }

    @Test
    void handlePaymentSuccess_group_changed_writesMarkGroupMemberPaid() {
        Order waitGroup = groupOrder(Constants.OrderStatus.WAIT_GROUP);
        when(orderDomainService.getOrderForUpdate(2L)).thenReturn(groupOrder(Constants.OrderStatus.CREATED));
        when(orderDomainService.handlePaymentSuccess(2L)).thenReturn(OrderStateTransition.changed(waitGroup));

        service.handlePaymentSuccess(PaymentSucceededEventMessage.builder().orderId(2L).paidAt(1786000000000L).build());

        verify(messagePublisher).publish(eq(Constants.MqTopic.GROUPBUY_COMMAND),
                eq(Constants.MqTag.MARK_GROUP_MEMBER_PAID), any(), anyString(), eq("MarkGroupMemberPaid:2"), isNull());
        verify(messagePublisher, never()).publish(eq(Constants.MqTopic.INVENTORY_COMMAND), any(), any(), any(), any(), any());
    }

    @Test
    void handlePaymentSuccess_noChange_writesNothing() {
        when(orderDomainService.getOrderForUpdate(1L)).thenReturn(normalOrder(Constants.OrderStatus.WAIT_SHIP));
        when(orderDomainService.handlePaymentSuccess(1L))
                .thenReturn(OrderStateTransition.noChange(normalOrder(Constants.OrderStatus.WAIT_SHIP)));

        service.handlePaymentSuccess(PaymentSucceededEventMessage.builder().orderId(1L).paidAt(1786000000000L).build());

        verify(messagePublisher, never()).publish(anyString(), anyString(), any(), anyString(), anyString(), anyString());
    }

    @Test
    void latePaymentOnCancelledOrderRequestsOnlyAFundsRefund() {
        Order cancelled = groupOrder(Constants.OrderStatus.CANCELLED);
        when(orderDomainService.getOrderForUpdate(2L)).thenReturn(cancelled);
        service.handlePaymentSuccess(PaymentSucceededEventMessage.builder().orderId(2L).paidAt(1000L).build());

        verify(messagePublisher).publish(eq(Constants.MqTopic.REFUND_COMMAND),
                eq(Constants.MqTag.CREATE_SYSTEM_REFUND), any(), eq("2"),
                eq("CreateSystemRefund:SYS_REFUND:2"), isNull());
        verifyNoMoreInteractions(messagePublisher);
        verify(orderDomainService, never()).handlePaymentSuccess(anyLong());
    }

    @Test
    void teamClosedRefundsPaidOrderEvenBeforeGroupBuySeesPayment() {
        Order paid = groupOrder(Constants.OrderStatus.WAIT_GROUP);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(orderDomainService.getOrderForUpdate(2L)).thenReturn(paid);
        when(orderDomainService.handleTeamTimeout(2L))
                .thenReturn(OrderStateTransition.changed(groupOrder(Constants.OrderStatus.REFUNDING)));
        service.handleTeamClosed(TeamClosedEventMessage.builder().teamId(10L).orderIds(List.of(2L)).build());

        verify(messagePublisher).publish(eq(Constants.MqTopic.REFUND_COMMAND),
                eq(Constants.MqTag.CREATE_SYSTEM_REFUND), any(), eq("2"),
                eq("CreateSystemRefund:SYS_REFUND:2"), isNull());
        verifyNoMoreInteractions(messagePublisher);
    }

    // ===== 退款成功：状态变化后通知库存、拼团、履约和营销 =====

    @Test
    void handleRefundSucceeded_changed_writesRefundOutbox() {
        Order refunded = groupOrder(Constants.OrderStatus.REFUNDED);
        refunded.setUserCouponId(5L);
        when(orderDomainService.markRefunded(2L)).thenReturn(OrderStateTransition.changed(refunded));

        service.handleRefundSucceeded(RefundSucceededEventMessage.builder().orderId(2L).refundId("refund-1").build());

        verify(messagePublisher).publish(eq(Constants.MqTopic.INVENTORY_COMMAND),
                eq(Constants.MqTag.REFUND_INVENTORY), any(), anyString(), eq("RefundInventory:refund-1:2"), isNull());
        verify(messagePublisher).publish(eq(Constants.MqTopic.GROUPBUY_COMMAND),
                eq(Constants.MqTag.REFUND_GROUP_MEMBER), any(), anyString(), eq("RefundGroupMember:refund-1:2"), isNull());
        verify(messagePublisher).publish(eq(Constants.MqTopic.FULFILLMENT_COMMAND),
                eq(Constants.MqTag.REFUND_FULFILLMENT), any(), anyString(), eq("RefundFulfillment:refund-1:2"), isNull());
        verify(messagePublisher).publish(eq(Constants.MqTopic.MARKETING_COMMAND),
                eq(Constants.MqTag.RESTORE_COUPON), any(), anyString(), eq("RestoreCoupon:refund-1:2"), isNull());
        verifyNoMoreInteractions(messagePublisher);
    }

    @Test
    void handleRefundSucceeded_noChange_writesNothing() {
        when(orderDomainService.markRefunded(2L))
                .thenReturn(OrderStateTransition.noChange(groupOrder(Constants.OrderStatus.REFUNDED)));

        service.handleRefundSucceeded(RefundSucceededEventMessage.builder().orderId(2L).refundId("refund-1").build());

        verify(messagePublisher, never()).publish(anyString(), anyString(), any(), anyString(), anyString(), anyString());
    }

    // ===== CancelUnpaidOrder：deadline/expectedStatus 校验 =====

    @Test
    void handleCancelUnpaidOrder_deadlineNotReached_throws() {
        long future = System.currentTimeMillis() + 60_000;
        assertThrows(AppException.class,
                () -> service.handleCancelUnpaidOrder(CancelUnpaidOrderCommandMessage.builder().orderId(1L)
                .expectedStatus(Constants.OrderStatus.CREATED).deadlineAt(future).build()));
        verify(orderDomainService, never()).handleTeamTimeout(anyLong());
    }

    @Test
    void handleCancelUnpaidOrder_statusMismatch_noOp() {
        Order paid = normalOrder(Constants.OrderStatus.WAIT_SHIP);
        when(orderDomainService.getOrderForUpdate(1L)).thenReturn(paid);

        // 订单已支付，expectedStatus=CREATED 不匹配 → 不取消
        service.handleCancelUnpaidOrder(CancelUnpaidOrderCommandMessage.builder().orderId(1L)
                .expectedStatus(Constants.OrderStatus.CREATED).deadlineAt(System.currentTimeMillis() - 1000).build());

        verify(orderDomainService, never()).handleTeamTimeout(anyLong());
        verify(messagePublisher, never()).publish(anyString(), anyString(), any(), anyString(), anyString(), anyString());
    }

    @Test
    void handleCancelUnpaidOrder_deadlinePassedAndCreated_cancelsOnce() {
        Order created = normalOrder(Constants.OrderStatus.CREATED);
        Order cancelled = normalOrder(Constants.OrderStatus.CANCELLED);
        when(orderDomainService.getOrderForUpdate(1L)).thenReturn(created);
        when(orderDomainService.handleTeamTimeout(1L)).thenReturn(OrderStateTransition.changed(cancelled));

        service.handleCancelUnpaidOrder(CancelUnpaidOrderCommandMessage.builder().orderId(1L)
                .expectedStatus(Constants.OrderStatus.CREATED).deadlineAt(System.currentTimeMillis() - 1000).build());

        verify(messagePublisher).publish(eq(Constants.MqTopic.INVENTORY_COMMAND),
                eq(Constants.MqTag.RELEASE_INVENTORY), any(), anyString(), eq("ReleaseInventory:1"), isNull());
        verify(messagePublisher).publish(eq(Constants.MqTopic.MARKETING_COMMAND),
                eq(Constants.MqTag.RELEASE_COUPON), any(), anyString(), eq("ReleaseCoupon:1"), isNull());
    }

    @Test
    void handleCancelUnpaidOrder_repeat_noReleaseTwice() {
        Order cancelled = normalOrder(Constants.OrderStatus.CANCELLED);
        when(orderDomainService.getOrderForUpdate(1L)).thenReturn(cancelled);

        // 重复关单：状态匹配但订单已取消（Domain 返回 no-op），不重复释放资源
        service.handleCancelUnpaidOrder(CancelUnpaidOrderCommandMessage.builder().orderId(1L)
                .expectedStatus(Constants.OrderStatus.CANCELLED).deadlineAt(System.currentTimeMillis() - 1000).build());

        verify(messagePublisher, never()).publish(anyString(), anyString(), any(), anyString(), anyString(), anyString());
    }

    // ===== markReceived：changed 才发 ReceiveFulfillment =====

    @Test
    void markReceived_changed_publishesReceiveFulfillment() {
        Order received = normalOrder(Constants.OrderStatus.RECEIVED);
        when(orderDomainService.markReceived(1L)).thenReturn(OrderStateTransition.changed(received));

        service.markReceived(1L);

        verify(messagePublisher).publish(eq(Constants.MqTopic.FULFILLMENT_COMMAND),
                eq(Constants.MqTag.RECEIVE_FULFILLMENT), any(), anyString(), eq("ReceiveFulfillment:1"), isNull());
    }

    @Test
    void markReceived_noChange_writesNothing() {
        when(orderDomainService.markReceived(1L)).thenReturn(OrderStateTransition.noChange(normalOrder(Constants.OrderStatus.RECEIVED)));

        service.markReceived(1L);

        verify(messagePublisher, never()).publish(anyString(), anyString(), any(), anyString(), anyString(), anyString());
    }
}
