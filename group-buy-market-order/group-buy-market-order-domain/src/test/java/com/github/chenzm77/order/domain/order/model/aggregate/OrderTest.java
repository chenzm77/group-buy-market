package com.github.chenzm77.order.domain.order.model.aggregate;

import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.exception.AppException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 阶段 0：订单状态机合法/非法/重复迁移测试 */
class OrderTest {

    private Order normalOrder() {
        return Order.create("req-1", 1L, Constants.OrderType.NORMAL, 100L, 200L,
                null, null, null, 2, 2000L, 1L);
    }

    private Order groupOrder() {
        return Order.create("req-2", 1L, Constants.OrderType.GROUP_BUY, 100L, 200L,
                300L, 400L, 500L, 1, 1000L, 1L);
    }

    @Test
    void normalPaySuccess_goesWaitShip() {
        Order o = normalOrder();
        o.paySuccess();
        assertEquals(Constants.OrderStatus.WAIT_SHIP, o.getStatus());
    }

    @Test
    void groupPaySuccess_goesWaitGroup() {
        Order o = groupOrder();
        o.paySuccess();
        assertEquals(Constants.OrderStatus.WAIT_GROUP, o.getStatus());
    }

    @Test
    void groupSuccess_goesWaitShip() {
        Order o = groupOrder();
        o.paySuccess();
        o.groupSuccess();
        assertEquals(Constants.OrderStatus.WAIT_SHIP, o.getStatus());
    }

    @Test
    void duplicatePaySuccess_throws() {
        Order o = normalOrder();
        o.paySuccess();
        assertThrows(AppException.class, o::paySuccess);
    }

    @Test
    void groupSuccessBeforePay_throws() {
        Order o = groupOrder();
        assertThrows(AppException.class, o::groupSuccess);
    }

    @Test
    void timeout_createdOrder_cancelled() {
        Order o = normalOrder();
        assertEquals(Constants.OrderStatus.CANCELLED, o.timeoutByGroupFailed());
    }

    @Test
    void timeout_waitGroupOrder_refunding() {
        Order o = groupOrder();
        o.paySuccess();
        assertEquals(Constants.OrderStatus.REFUNDING, o.timeoutByGroupFailed());
    }

    @Test
    void fulfillmentChain_shipArriveReceive() {
        Order o = normalOrder();
        o.paySuccess();
        o.markShipped();
        o.markArrived();
        o.markReceived();
        assertEquals(Constants.OrderStatus.RECEIVED, o.getStatus());
    }

    @Test
    void markShippedBeforePay_throws() {
        Order o = normalOrder();
        assertThrows(AppException.class, o::markShipped);
    }

    @Test
    void refundChain_receivedToRefunded() {
        Order o = normalOrder();
        o.paySuccess();
        o.markShipped();
        o.markArrived();
        o.markReceived();
        o.markRefundApplying();
        o.markRefunding();
        o.markRefunded();
        assertEquals(Constants.OrderStatus.REFUNDED, o.getStatus());
    }

    @Test
    void refundRejected_branch() {
        Order o = normalOrder();
        o.paySuccess();
        o.markShipped();
        o.markArrived();
        o.markReceived();
        o.markRefundApplying();
        o.markRefundRejected();
        assertEquals(Constants.OrderStatus.REFUND_REJECTED, o.getStatus());
    }

    @Test
    void refundWithoutReceive_throws() {
        Order o = normalOrder();
        o.paySuccess();
        assertThrows(AppException.class, o::markRefundApplying);
    }

    @Test
    void assertOwner_mismatch_throws() {
        Order o = normalOrder();
        assertThrows(AppException.class, () -> o.assertOwner(999L));
    }
}
