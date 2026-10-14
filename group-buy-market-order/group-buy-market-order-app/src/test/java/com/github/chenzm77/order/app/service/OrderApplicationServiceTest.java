package com.github.chenzm77.order.app.service;

import com.github.chenzm77.order.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.service.OrderDomainService;
import com.github.chenzm77.order.domain.order.model.valueobject.OrderStateTransition;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.common.exception.AppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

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
    private OrderApplicationService service;

    @BeforeEach
    void setUp() throws Exception {
        service = new OrderApplicationService();
        inject(service, "orderDomainService", orderDomainService);
        inject(service, "messagePublisher", messagePublisher);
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
        assertEquals(Long.valueOf(1L), service.queryOrder(1L, 1L).getOrderId());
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

        service.handlePaymentSuccess(1L, 1786000000000L);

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
        when(orderDomainService.handlePaymentSuccess(2L)).thenReturn(OrderStateTransition.changed(waitGroup));

        service.handlePaymentSuccess(2L, 1786000000000L);

        verify(messagePublisher).publish(eq(Constants.MqTopic.GROUPBUY_COMMAND),
                eq(Constants.MqTag.MARK_GROUP_MEMBER_PAID), any(), anyString(), eq("MarkGroupMemberPaid:2"), isNull());
        verify(messagePublisher, never()).publish(eq(Constants.MqTopic.INVENTORY_COMMAND), any(), any(), any(), any(), any());
    }

    @Test
    void handlePaymentSuccess_noChange_writesNothing() {
        when(orderDomainService.handlePaymentSuccess(1L))
                .thenReturn(OrderStateTransition.noChange(normalOrder(Constants.OrderStatus.WAIT_SHIP)));

        service.handlePaymentSuccess(1L, 1786000000000L);

        verify(messagePublisher, never()).publish(anyString(), anyString(), any(), anyString(), anyString(), anyString());
    }

    // ===== 退款成功：changed 才写五类退款 Outbox =====

    @Test
    void handleRefundSucceeded_changed_writesRefundOutbox() {
        Order refunded = groupOrder(Constants.OrderStatus.REFUNDED);
        refunded.setUserCouponId(5L);
        when(orderDomainService.markRefunded(2L)).thenReturn(OrderStateTransition.changed(refunded));

        service.handleRefundSucceeded(2L, "refund-1");

        verify(messagePublisher).publish(eq(Constants.MqTopic.ORDER_EVENT),
                eq(Constants.MqTag.ORDER_REFUNDED), any(), anyString(), eq("OrderRefunded:refund-1:2"), isNull());
        verify(messagePublisher).publish(eq(Constants.MqTopic.INVENTORY_COMMAND),
                eq(Constants.MqTag.REFUND_INVENTORY), any(), anyString(), eq("RefundInventory:refund-1:2"), isNull());
        verify(messagePublisher).publish(eq(Constants.MqTopic.GROUPBUY_COMMAND),
                eq(Constants.MqTag.REFUND_GROUP_MEMBER), any(), anyString(), eq("RefundGroupMember:refund-1:2"), isNull());
        verify(messagePublisher).publish(eq(Constants.MqTopic.FULFILLMENT_COMMAND),
                eq(Constants.MqTag.REFUND_FULFILLMENT), any(), anyString(), eq("RefundFulfillment:refund-1:2"), isNull());
        verify(messagePublisher).publish(eq(Constants.MqTopic.MARKETING_COMMAND),
                eq(Constants.MqTag.RESTORE_COUPON), any(), anyString(), eq("RestoreCoupon:refund-1:2"), isNull());
    }

    @Test
    void handleRefundSucceeded_noChange_writesNothing() {
        when(orderDomainService.markRefunded(2L))
                .thenReturn(OrderStateTransition.noChange(groupOrder(Constants.OrderStatus.REFUNDED)));

        service.handleRefundSucceeded(2L, "refund-1");

        verify(messagePublisher, never()).publish(anyString(), anyString(), any(), anyString(), anyString(), anyString());
    }

    // ===== CancelUnpaidOrder：deadline/expectedStatus 校验 =====

    @Test
    void handleCancelUnpaidOrder_deadlineNotReached_throws() {
        long future = System.currentTimeMillis() + 60_000;
        assertThrows(AppException.class,
                () -> service.handleCancelUnpaidOrder(1L, Constants.OrderStatus.CREATED, future));
        verify(orderDomainService, never()).handleTeamTimeout(anyLong());
    }

    @Test
    void handleCancelUnpaidOrder_statusMismatch_noOp() {
        Order paid = normalOrder(Constants.OrderStatus.WAIT_SHIP);
        when(orderDomainService.getOrder(1L)).thenReturn(paid);

        // 订单已支付，expectedStatus=CREATED 不匹配 → 不取消
        service.handleCancelUnpaidOrder(1L, Constants.OrderStatus.CREATED, System.currentTimeMillis() - 1000);

        verify(orderDomainService, never()).handleTeamTimeout(anyLong());
        verify(messagePublisher, never()).publish(anyString(), anyString(), any(), anyString(), anyString(), anyString());
    }

    @Test
    void handleCancelUnpaidOrder_deadlinePassedAndCreated_cancelsOnce() {
        Order created = normalOrder(Constants.OrderStatus.CREATED);
        Order cancelled = normalOrder(Constants.OrderStatus.CANCELLED);
        when(orderDomainService.getOrder(1L)).thenReturn(created);
        when(orderDomainService.handleTeamTimeout(1L)).thenReturn(OrderStateTransition.changed(cancelled));

        service.handleCancelUnpaidOrder(1L, Constants.OrderStatus.CREATED, System.currentTimeMillis() - 1000);

        verify(messagePublisher).publish(eq(Constants.MqTopic.INVENTORY_COMMAND),
                eq(Constants.MqTag.RELEASE_INVENTORY), any(), anyString(), eq("ReleaseInventory:1"), isNull());
        verify(messagePublisher).publish(eq(Constants.MqTopic.MARKETING_COMMAND),
                eq(Constants.MqTag.RELEASE_COUPON), any(), anyString(), eq("ReleaseCoupon:1"), isNull());
    }

    @Test
    void handleCancelUnpaidOrder_repeat_noReleaseTwice() {
        Order cancelled = normalOrder(Constants.OrderStatus.CANCELLED);
        when(orderDomainService.getOrder(1L)).thenReturn(cancelled);
        when(orderDomainService.handleTeamTimeout(1L)).thenReturn(OrderStateTransition.noChange(cancelled));

        // 重复关单：状态匹配但订单已取消（Domain 返回 no-op），不重复释放资源
        service.handleCancelUnpaidOrder(1L, Constants.OrderStatus.CANCELLED, System.currentTimeMillis() - 1000);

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
