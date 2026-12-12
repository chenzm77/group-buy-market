package com.github.chenzm77.order.app.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.order.api.dto.QueryOrderRequestDTO;
import com.github.chenzm77.order.api.dto.RetrySystemRefundCommandDTO;
import com.github.chenzm77.order.app.integration.inbound.event.PaymentRefundedEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.PaymentRefundFailedEventMessage;
import com.github.chenzm77.order.app.integration.outbound.command.RefundPaymentCommand;
import com.github.chenzm77.order.app.acl.PaymentDecisionProvider;
import com.github.chenzm77.order.app.acl.PaymentDecisionProvider.Decision;
import com.github.chenzm77.order.app.acl.PaymentDecisionProvider.Status;
import com.github.chenzm77.order.app.integration.inbound.command.CancelUnpaidOrderCommandMessage;
import com.github.chenzm77.order.app.integration.inbound.event.PaymentSucceededEventMessage;
import com.github.chenzm77.order.app.integration.inbound.event.RefundStatusChangedEventMessage;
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
    @Mock private PaymentDecisionProvider paymentDecisions;
    private OrderApplicationService service;

    @BeforeEach
    void setUp() throws Exception {
        service = new OrderApplicationService();
        inject(service, "orders", orders);
        inject(service, "orderDomainService", orderDomainService);
        inject(service, "messagePublisher", messagePublisher);
        inject(service, "transactionManager", transactionManager);
        inject(service, "paymentDecisions", paymentDecisions);
    }

    @Test
    void teamSuccessCommitsEachOrderAndContinuesAfterOneItemFails() {
        when(transactionManager.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        when(orderDomainService.handleGroupSuccessForOrder(1L, 10L)).thenThrow(new IllegalStateException("failed item"));
        when(orderDomainService.handleGroupSuccessForOrder(2L, 10L)).thenReturn(OrderStateTransition.noChange(groupOrder(Constants.OrderStatus.WAIT_SHIP)));
        when(orderDomainService.handleGroupSuccessForOrder(3L, 10L)).thenReturn(OrderStateTransition.noChange(groupOrder(Constants.OrderStatus.WAIT_SHIP)));

        TeamSucceededEventMessage message = TeamSucceededEventMessage.builder()
                .teamId(10L).orderIds(Arrays.asList(1L, 2L, null, 2L, 3L)).build();
        assertThrows(RuntimeException.class, () -> service.handleTeamSucceeded(message));

        verify(orderDomainService).handleGroupSuccessForOrder(1L, 10L);
        verify(orderDomainService).handleGroupSuccessForOrder(2L, 10L);
        verify(orderDomainService).handleGroupSuccessForOrder(3L, 10L);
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
        Order first = groupOrder(Constants.OrderStatus.CREATED);
        when(orderDomainService.getOrderForUpdate(1L)).thenReturn(first);
        Order second = groupOrder(Constants.OrderStatus.WAIT_GROUP);
        when(orderDomainService.getOrderForUpdate(2L)).thenReturn(second);
        when(orderDomainService.handleTeamTimeout(first)).thenThrow(new IllegalStateException("failed cancel"));
        when(orderDomainService.handleTeamTimeout(second)).thenReturn(OrderStateTransition.noChange(groupOrder(Constants.OrderStatus.CLOSED)));
        TeamClosedEventMessage message = TeamClosedEventMessage.builder()
                .teamId(10L).orderIds(Arrays.asList(1L, null, 1L, 2L, 2L)).build();

        assertThrows(RuntimeException.class, () -> service.handleTeamClosed(message));

        verify(orderDomainService).handleTeamTimeout(first);
        verify(orderDomainService).handleTeamTimeout(second);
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

    private final com.github.chenzm77.order.domain.order.repository.OrderRepository orders =
            mock(com.github.chenzm77.order.domain.order.repository.OrderRepository.class);

    private Order normalOrder(String status) {
        Order o = Order.create("req-1", 1L, Constants.OrderType.NORMAL, 100L, 200L,
                null, null, null, 1, 1000L, 1L);
        o.setId(1L);
        o.setUserCouponId(5L);
        o.setStatus(status);
        o.setShippingAddress(new com.github.chenzm77.order.domain.order.model.valueobject.ShippingAddress(
                "name", "13800000000", "p", "c", "d", "street"));
        o.setItems(List.of(com.github.chenzm77.order.domain.order.model.entity.OrderItem.builder()
                .skuId(200L).quantity(1).build()));
        return o;
    }

    private Order groupOrder(String status) {
        Order o = Order.create("req-2", 1L, Constants.OrderType.GROUP_BUY, 100L, 200L, 300L,
                10L, 20L, 1, 1000L, 1L);
        o.setId(2L);
        o.setUserCouponId(null);
        o.setStatus(status);
        o.setShippingAddress(new com.github.chenzm77.order.domain.order.model.valueobject.ShippingAddress(
                "name", "13800000000", "p", "c", "d", "street"));
        o.setItems(List.of(com.github.chenzm77.order.domain.order.model.entity.OrderItem.builder()
                .skuId(200L).quantity(1).build()));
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
        when(orderDomainService.handlePaymentSuccess(any(Order.class))).thenReturn(OrderStateTransition.changed(waitShip));
        when(orderDomainService.getOrderForUpdate(1L)).thenReturn(normalOrder(Constants.OrderStatus.CREATED));

        service.handlePaymentSuccess(PaymentSucceededEventMessage.builder().orderId(1L).paidAt(1786000000000L).paidAmount(1000L).build());

        // MarkOrderInventorySold + CreateFulfillment + OrderReadyToShip + UseCoupon
        verify(messagePublisher).publish(eq(Constants.MqTopic.INVENTORY_COMMAND),
                eq(Constants.MqTag.MARK_ORDER_INVENTORY_SOLD), any(), anyString(), eq("MarkOrderInventorySold:1"), isNull());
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
        when(orderDomainService.handlePaymentSuccess(any(Order.class))).thenReturn(OrderStateTransition.changed(waitGroup));

        service.handlePaymentSuccess(PaymentSucceededEventMessage.builder().orderId(2L).paidAt(1786000000000L).paidAmount(1000L).build());

        verify(messagePublisher).publish(eq(Constants.MqTopic.GROUPBUY_COMMAND),
                eq(Constants.MqTag.MARK_GROUP_MEMBER_PAID), any(), anyString(), eq("MarkGroupMemberPaid:2"), isNull());
        verify(messagePublisher, never()).publish(eq(Constants.MqTopic.INVENTORY_COMMAND), any(), any(), any(), any(), any());
    }

    @Test
    void handlePaymentSuccess_noChange_writesNothing() {
        when(orderDomainService.getOrderForUpdate(1L)).thenReturn(normalOrder(Constants.OrderStatus.WAIT_SHIP));
        when(orderDomainService.handlePaymentSuccess(any(Order.class)))
                .thenReturn(OrderStateTransition.noChange(normalOrder(Constants.OrderStatus.WAIT_SHIP)));

        service.handlePaymentSuccess(PaymentSucceededEventMessage.builder().orderId(1L).paidAt(1786000000000L).paidAmount(1000L).build());

        verify(messagePublisher, never()).publish(anyString(), anyString(), any(), anyString(), anyString(), anyString());
    }

    @Test
    void latePaymentOnCancelledOrderRequestsOnlyAFundsRefund() {
        Order cancelled = groupOrder(Constants.OrderStatus.CANCELLED);
        when(orderDomainService.getOrderForUpdate(2L)).thenReturn(cancelled);
        service.handlePaymentSuccess(PaymentSucceededEventMessage.builder().orderId(2L).paidAt(1000L).paidAmount(1000L).build());

        verify(messagePublisher).publish(eq(Constants.MqTopic.PAYMENT_COMMAND),
                eq(Constants.MqTag.REFUND_PAYMENT), argThat(value ->
                        value instanceof RefundPaymentCommand command && "ORDER".equals(command.getRefundSource())),
                eq("2"), eq("RefundPayment:SYS_2:1"), eq("2"));
        verify(orders).saveSystemRefund(cancelled);
        assertEquals("REFUNDING", cancelled.getSystemRefundStatus());
        verifyNoMoreInteractions(messagePublisher);
        verify(orderDomainService, never()).handlePaymentSuccess(any(Order.class));
    }

    @Test
    void teamClosedRefundsPaidOrderEvenBeforeGroupBuySeesPayment() {
        Order paid = groupOrder(Constants.OrderStatus.WAIT_GROUP);
        Order closed = groupOrder(Constants.OrderStatus.CLOSED);
        closed.setUserCouponId(5L);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(orderDomainService.getOrderForUpdate(2L)).thenReturn(paid, closed);
        when(orderDomainService.handleTeamTimeout(any(Order.class))).thenReturn(
                OrderStateTransition.changed(closed), OrderStateTransition.noChange(closed));
        var teamClosed = TeamClosedEventMessage.builder().teamId(10L).orderIds(List.of(2L)).build();
        service.handleTeamClosed(teamClosed);
        service.handleTeamClosed(teamClosed);

        verify(orders).saveSystemRefund(closed);
        verify(messagePublisher).publish(eq(Constants.MqTopic.PAYMENT_COMMAND),
                eq(Constants.MqTag.REFUND_PAYMENT), any(), eq("2"), eq("RefundPayment:SYS_2:1"), eq("2"));
        verify(messagePublisher).publish(eq(Constants.MqTopic.INVENTORY_COMMAND),
                eq(Constants.MqTag.REVERSE_ORDER_INVENTORY), any(), eq("2"), eq("ReverseOrderInventory:SYS_2:2"), isNull());
        verify(messagePublisher).publish(eq(Constants.MqTopic.MARKETING_COMMAND),
                eq(Constants.MqTag.RESTORE_COUPON), any(), eq("2"), eq("RestoreCoupon:SYS_2:2"), isNull());
        verifyNoMoreInteractions(messagePublisher);

        service.handlePaymentRefunded(systemRefunded());
        service.handlePaymentRefunded(systemRefunded());
        verify(messagePublisher).publish(eq(Constants.MqTopic.GROUPBUY_COMMAND),
                eq(Constants.MqTag.REFUND_GROUP_MEMBER), any(), eq("2"), eq("RefundGroupMember:SYS_2:2"), isNull());
        assertEquals("REFUNDED", closed.getSystemRefundStatus());
    }

    @Test
    void refundProjectsSeparatelyAndSendsOnlyRelevantResourceCommands() {
        Order received = groupOrder(Constants.OrderStatus.RECEIVED);
        received.setUserCouponId(5L);
        when(orderDomainService.getOrderForUpdate(2L)).thenReturn(received);
        when(orders.updateAfterSales(2L, 5L, "REFUNDED")).thenReturn(1);

        service.handleRefundStatusChanged(refund(5L, "RETURN_AND_REFUND", "SUCCESS"));

        verify(messagePublisher).publish(eq(Constants.MqTopic.INVENTORY_COMMAND),
                eq(Constants.MqTag.REVERSE_ORDER_INVENTORY), argThat(command ->
                        command instanceof com.github.chenzm77.order.app.integration.outbound.command.ReverseOrderInventoryCommand inventory
                                && Boolean.FALSE.equals(inventory.getRestock())), eq("2"), eq("ReverseOrderInventory:R1:2"), isNull());
        verify(messagePublisher).publish(eq(Constants.MqTopic.GROUPBUY_COMMAND),
                eq(Constants.MqTag.REFUND_GROUP_MEMBER), any(), eq("2"), eq("RefundGroupMember:R1:2"), isNull());
        verify(messagePublisher).publish(eq(Constants.MqTopic.MARKETING_COMMAND),
                eq(Constants.MqTag.RESTORE_COUPON), any(), eq("2"), eq("RestoreCoupon:R1:2"), isNull());
        verifyNoMoreInteractions(messagePublisher);
        verify(orders, never()).casUpdateStatus(anyLong(), anyString(), anyString());
    }

    @Test
    void lateOrDuplicateRefundEventsDoNotRegressOrder() {
        Order received = groupOrder(Constants.OrderStatus.RECEIVED);
        received.setRefundVersion(5L);
        when(orderDomainService.getOrderForUpdate(2L)).thenReturn(received);
        service.handleRefundStatusChanged(refund(3L, "RETURN_AND_REFUND", "REFUNDING"));
        service.handleRefundStatusChanged(refund(5L, "RETURN_AND_REFUND", "SUCCESS"));
        verifyNoInteractions(orders, messagePublisher);
    }

    @Test
    void latePaymentRefundDoesNotRestoreAlreadyReleasedResources() {
        Order cancelled = groupOrder(Constants.OrderStatus.CANCELLED);
        cancelled.startSystemRefund("PAYMENT_AFTER_ORDER_CLOSED");
        when(orderDomainService.getOrderForUpdate(2L)).thenReturn(cancelled);
        service.handlePaymentRefunded(systemRefunded());
        assertEquals("REFUNDED", cancelled.getSystemRefundStatus());
        assertEquals("CANCELLED", cancelled.getStatus());
        verify(orders).saveSystemRefund(cancelled);
        verifyNoInteractions(messagePublisher);
    }

    @Test
    void systemRefundRetryKeepsTheSameRefundNoAndIgnoresStaleFailure() {
        Order cancelled = groupOrder(Constants.OrderStatus.CANCELLED);
        cancelled.startSystemRefund("PAYMENT_AFTER_DEADLINE");
        when(orderDomainService.getOrderForUpdate(2L)).thenReturn(cancelled);
        var failure = PaymentRefundFailedEventMessage.builder().refundNo("SYS_2").refundSource("ORDER")
                .orderId(2L).refundAmount(1000L).refundVersion(1L).build();

        service.handlePaymentRefundFailed(failure);
        assertEquals("FAILED", cancelled.getSystemRefundStatus());

        var retry = new RetrySystemRefundCommandDTO(2L, 1L);
        service.retrySystemRefund(retry);
        assertThrows(AppException.class, () -> service.retrySystemRefund(retry));
        service.handlePaymentRefundFailed(failure);
        assertEquals("REFUNDING", cancelled.getSystemRefundStatus());
        assertEquals(2L, cancelled.getSystemRefundVersion());
        verify(messagePublisher).publish(eq(Constants.MqTopic.PAYMENT_COMMAND), eq(Constants.MqTag.REFUND_PAYMENT),
                any(), eq("2"), eq("RefundPayment:SYS_2:2"), eq("2"));

        service.handlePaymentRefunded(systemRefunded());
        service.handlePaymentRefundFailed(failure);
        assertEquals("REFUNDED", cancelled.getSystemRefundStatus());
        verify(orders, times(3)).saveSystemRefund(cancelled);
        verifyNoMoreInteractions(messagePublisher);
    }

    @Test
    void afterSalesPaymentResultDoesNotUpdateSystemRefund() {
        var message = systemRefunded();
        message.setRefundSource("AFTER_SALES");
        service.handlePaymentRefunded(message);
        verifyNoInteractions(orderDomainService, orders, messagePublisher);
    }

    @Test
    void successfulBeforeShipmentRefundCanArriveBeforeProcessingEvent() {
        Order order = groupOrder(Constants.OrderStatus.WAIT_SHIP);
        when(orderDomainService.getOrderForUpdate(2L)).thenReturn(order);
        when(orders.casUpdateStatus(2L, "WAIT_SHIP", "CLOSED")).thenReturn(1);
        when(orders.updateAfterSales(2L, 3L, "REFUNDED")).thenAnswer(call -> {
            order.setStatus("CLOSED");
            order.setAfterSalesStatus("REFUNDED");
            order.setRefundVersion(3L);
            return 1;
        });
        var message = refund(3L, "BEFORE_SHIPMENT_REFUND", "SUCCESS");
        message.setRestock(true);
        service.handleRefundStatusChanged(message);
        service.handleRefundStatusChanged(refund(2L, "BEFORE_SHIPMENT_REFUND", "REFUNDING"));

        verify(orders).casUpdateStatus(2L, "WAIT_SHIP", "CLOSED");
        verify(messagePublisher).publish(eq(Constants.MqTopic.INVENTORY_COMMAND),
                eq(Constants.MqTag.REVERSE_ORDER_INVENTORY), any(), eq("2"), eq("ReverseOrderInventory:R1:2"), isNull());
    }

    @Test
    void acceptedBeforeShipmentRefundRestoresResourcesBeforeFundsSucceed() {
        Order order = groupOrder(Constants.OrderStatus.WAIT_SHIP);
        Order closed = groupOrder(Constants.OrderStatus.CLOSED);
        closed.setAfterSalesStatus("REFUNDING");
        closed.setRefundVersion(2L);
        when(orderDomainService.getOrderForUpdate(2L)).thenReturn(order, closed);
        when(orders.casUpdateStatus(2L, "WAIT_SHIP", "CLOSED")).thenReturn(1);
        when(orders.updateAfterSales(2L, 2L, "REFUNDING")).thenReturn(1);
        when(orders.updateAfterSales(2L, 3L, "FAILED")).thenReturn(1);

        var processing = refund(2L, "BEFORE_SHIPMENT_REFUND", "REFUNDING");
        processing.setRestock(true);
        service.handleRefundStatusChanged(processing);
        service.handleRefundStatusChanged(refund(3L, "BEFORE_SHIPMENT_REFUND", "FAILED"));

        verify(orders).casUpdateStatus(2L, "WAIT_SHIP", "CLOSED");
        verify(messagePublisher).publish(eq(Constants.MqTopic.INVENTORY_COMMAND),
                eq(Constants.MqTag.REVERSE_ORDER_INVENTORY), any(), eq("2"), eq("ReverseOrderInventory:R1:2"), isNull());
        verifyNoMoreInteractions(messagePublisher);
    }

    private PaymentRefundedEventMessage systemRefunded() {
        return PaymentRefundedEventMessage.builder().refundNo("SYS_2").refundSource("ORDER")
                .orderId(2L).refundAmount(1000L).refundedAt(2000L).build();
    }

    private RefundStatusChangedEventMessage refund(long version, String type, String status) {
        return RefundStatusChangedEventMessage.builder().refundStatus(status).orderId(2L).userId(1L).refundId(7L).refundNo("R1")
                .refundAmount(1000L).refundVersion(version).refundType(type).restock(false).build();
    }

    // ===== CancelUnpaidOrder：deadline/expectedStatus 校验 =====

    @Test
    void handleCancelUnpaidOrder_deadlineNotReached_throws() {
        long future = System.currentTimeMillis() + 60_000;
        assertThrows(AppException.class,
                () -> service.handleCancelUnpaidOrder(CancelUnpaidOrderCommandMessage.builder().orderId(1L)
                .expectedStatus(Constants.OrderStatus.CREATED).deadlineAt(future).build()));
        verify(orderDomainService, never()).handleTeamTimeout(any(Order.class));
    }

    @Test
    void handleCancelUnpaidOrder_statusMismatch_noOp() {
        Order paid = normalOrder(Constants.OrderStatus.WAIT_SHIP);
        when(orderDomainService.getOrder(1L)).thenReturn(paid);

        // 订单已支付，expectedStatus=CREATED 不匹配 → 不取消
        service.handleCancelUnpaidOrder(CancelUnpaidOrderCommandMessage.builder().orderId(1L)
                .expectedStatus(Constants.OrderStatus.CREATED).deadlineAt(System.currentTimeMillis() - 1000).build());

        verify(orderDomainService, never()).handleTeamTimeout(any(Order.class));
        verify(messagePublisher, never()).publish(anyString(), anyString(), any(), anyString(), anyString(), anyString());
    }

    @Test
    void handleCancelUnpaidOrder_deadlinePassedAndCreated_cancelsOnce() {
        Order created = normalOrder(Constants.OrderStatus.CREATED);
        Order cancelled = normalOrder(Constants.OrderStatus.CANCELLED);
        when(orderDomainService.getOrder(1L)).thenReturn(created);
        when(orderDomainService.getOrderForUpdate(1L)).thenReturn(created);
        when(paymentDecisions.query(eq(1L), anyLong())).thenReturn(new Decision(Status.UNPAID, null, null, null, null));
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(orderDomainService.handleTeamTimeout(any(Order.class))).thenReturn(OrderStateTransition.changed(cancelled));

        service.handleCancelUnpaidOrder(CancelUnpaidOrderCommandMessage.builder().orderId(1L)
                .expectedStatus(Constants.OrderStatus.CREATED).deadlineAt(System.currentTimeMillis() - 1000).build());

        verify(messagePublisher).publish(eq(Constants.MqTopic.INVENTORY_COMMAND),
                eq(Constants.MqTag.RELEASE_ORDER_INVENTORY), any(), anyString(), eq("ReleaseOrderInventory:1"), isNull());
        verify(messagePublisher).publish(eq(Constants.MqTopic.MARKETING_COMMAND),
                eq(Constants.MqTag.RELEASE_COUPON), any(), anyString(), eq("ReleaseCoupon:1"), isNull());
    }

    @Test
    void handleCancelUnpaidOrder_repeat_noReleaseTwice() {
        Order cancelled = normalOrder(Constants.OrderStatus.CANCELLED);
        when(orderDomainService.getOrder(1L)).thenReturn(cancelled);

        // 重复关单：状态匹配但订单已取消（Domain 返回 no-op），不重复释放资源
        service.handleCancelUnpaidOrder(CancelUnpaidOrderCommandMessage.builder().orderId(1L)
                .expectedStatus(Constants.OrderStatus.CANCELLED).deadlineAt(System.currentTimeMillis() - 1000).build());

        verify(messagePublisher, never()).publish(anyString(), anyString(), any(), anyString(), anyString(), anyString());
    }

    @Test
    void unknownPaymentDefersCancellationDuringGraceWindow() {
        Order awaiting = normalOrder(Constants.OrderStatus.CREATED);
        awaiting.setPaymentDeadlineAt(System.currentTimeMillis() - 1_000);
        when(orderDomainService.getOrder(1L)).thenReturn(awaiting);
        when(paymentDecisions.query(1L, awaiting.getPaymentDeadlineAt()))
                .thenReturn(new Decision(Status.UNKNOWN, null, null, null, null));

        assertThrows(IllegalStateException.class, () -> service.handleCancelUnpaidOrder(
                CancelUnpaidOrderCommandMessage.builder().orderId(1L).deadlineAt(awaiting.getPaymentDeadlineAt()).build()));
        verifyNoInteractions(transactionManager, messagePublisher);
    }

    @Test
    void cutoffReconciliationPreservesOnTimePaymentWhenCallbackIsMissing() {
        Order awaiting = normalOrder(Constants.OrderStatus.CREATED);
        long deadline = System.currentTimeMillis() - 1_000;
        awaiting.setPaymentDeadlineAt(deadline);
        Order paid = normalOrder(Constants.OrderStatus.WAIT_SHIP);
        when(orderDomainService.getOrder(1L)).thenReturn(awaiting, paid);
        when(orderDomainService.getOrderForUpdate(1L)).thenReturn(awaiting);
        when(orderDomainService.handlePaymentSuccess(any(Order.class))).thenReturn(OrderStateTransition.changed(paid));
        when(paymentDecisions.query(1L, deadline))
                .thenReturn(new Decision(Status.PAID, "P1", 1000L, "ALIPAY", deadline - 500));
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        service.handleCancelUnpaidOrder(CancelUnpaidOrderCommandMessage.builder().orderId(1L).deadlineAt(deadline).build());
        verify(orderDomainService, never()).handleTeamTimeout(any(Order.class));
        verify(messagePublisher).publish(eq(Constants.MqTopic.FULFILLMENT_COMMAND),
                eq(Constants.MqTag.CREATE_FULFILLMENT), any(), anyString(), eq("CreateFulfillment:1"), isNull());
        var callOrder = inOrder(paymentDecisions, transactionManager);
        callOrder.verify(paymentDecisions).query(1L, deadline);
        callOrder.verify(transactionManager).getTransaction(any());
    }

    @Test
    void receivedEventUpdatesTheOrderWithoutSendingACommandBack() {
        service.markReceived(1L);
        verify(orderDomainService).markReceived(1L);
        verifyNoInteractions(messagePublisher);
    }

    @Test
    void expiredOrderScanContinuesPastFailedItemsAndWrapsTheCursor() {
        when(orders.findExpiredUnpaid(anyLong(), eq(0L), eq(2))).thenReturn(List.of(1L, 2L));
        when(orders.findExpiredUnpaid(anyLong(), eq(2L), eq(2))).thenReturn(List.of());
        when(orderDomainService.getOrder(1L)).thenThrow(new IllegalStateException("temporary failure"));
        Order order = normalOrder(Constants.OrderStatus.CREATED);
        order.setId(2L);
        order.setPaymentDeadlineAt(System.currentTimeMillis() - 1000);
        when(orderDomainService.getOrder(2L)).thenReturn(order);
        when(orderDomainService.getOrderForUpdate(2L)).thenReturn(order);
        when(paymentDecisions.query(2L, order.getPaymentDeadlineAt()))
                .thenReturn(new Decision(Status.UNPAID, null, null, null, null));
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(orderDomainService.handleTeamTimeout(order)).thenReturn(OrderStateTransition.changed(order));

        long cursor = service.scanExpiredUnpaid(0, 2);
        assertEquals(2L, cursor);
        assertEquals(0L, service.scanExpiredUnpaid(cursor, 2));
        verify(messagePublisher).publish(eq(Constants.MqTopic.PAYMENT_COMMAND), eq(Constants.MqTag.CLOSE_PAYMENT),
                any(), eq("2"), eq("ClosePayment:2"), eq("2"));
        verify(transactionManager).commit(any());
    }

    @Test
    void listOrdersScopesByCallerAndValidatesCursor() {
        var request = new com.github.chenzm77.order.api.dto.ListOrdersRequestDTO();
        request.setBeforeOrderId(10L);
        assertThrows(AppException.class, () -> service.listOrders(request, 1L));
        request.setBeforeCreateTime(100L);
        request.setFilter("WAIT_RECEIVE");
        when(orders.findUserOrders(1L, "WAIT_RECEIVE", 100L, 10L, 20))
                .thenReturn(List.of(normalOrder(Constants.OrderStatus.ARRIVED)));
        assertEquals(200L, service.listOrders(request, 1L).getFirst().getItems().getFirst().getSkuId());
        request.setLimit(101);
        assertThrows(AppException.class, () -> service.listOrders(request, 1L));
    }
}
