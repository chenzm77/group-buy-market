package com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate;

import com.github.chenzm77.marketing.types.common.Constants;
import com.github.chenzm77.common.exception.AppException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** M3：订单券 TCC 状态机单测（19.5：Try 幂等、Confirm/Use/Release/Restore 重复正确、墓碑拒迟到） */
class OrderCouponTccTest {

    private OrderCoupon reserved() {
        OrderCoupon oc = new OrderCoupon();
        oc.reserveAsNew(10001L, 5L, 1L, 100L, 200L, "fp-1");
        return oc;
    }

    @Test
    void reserveAsNew_setsReserved() {
        OrderCoupon oc = reserved();
        assertEquals(Constants.OrderCouponStatus.RESERVED, oc.getStatus());
        assertEquals(10001L, oc.getOrderId());
        assertEquals(200L, oc.getDiscountAmountSnapshot());
    }

    @Test
    void confirm_reservedToOrderConfirmed_idempotent() {
        OrderCoupon oc = reserved();
        assertTrue(oc.markCreationConfirmed());
        assertEquals(Constants.OrderCouponStatus.ORDER_CONFIRMED, oc.getStatus());
        assertFalse(oc.markCreationConfirmed());
    }

    @Test
    void use_fromReservedOrConfirmed_toUsed() {
        OrderCoupon fromReserved = reserved();
        assertTrue(fromReserved.markUsed());
        assertEquals(Constants.OrderCouponStatus.USED, fromReserved.getStatus());
        assertFalse(fromReserved.markUsed());

        OrderCoupon fromConfirmed = reserved();
        fromConfirmed.markCreationConfirmed();
        assertTrue(fromConfirmed.markUsed());
    }

    @Test
    void release_fromReserved_releases() {
        OrderCoupon oc = reserved();
        assertTrue(oc.release("USER_CANCEL"));
        assertEquals(Constants.OrderCouponStatus.RELEASED, oc.getStatus());
        assertFalse(oc.release("USER_CANCEL"));
    }

    @Test
    void release_used_throws() {
        OrderCoupon oc = reserved();
        oc.markUsed();
        assertThrows(AppException.class, () -> oc.release("USER_CANCEL"));
    }

    @Test
    void restore_fromUsed_restored() {
        OrderCoupon oc = reserved();
        oc.markUsed();
        assertTrue(oc.restore("R1"));
        assertEquals(Constants.OrderCouponStatus.RESTORED, oc.getStatus());
        assertFalse(oc.restore("R1"));
    }

    @Test
    void refundBeforeUseConsumesLateUseAndConfirm() {
        OrderCoupon branch = reserved();
        assertTrue(branch.restore("refund-1"));
        assertFalse(branch.markUsed());
        assertFalse(branch.markCreationConfirmed());
        assertEquals(Constants.OrderCouponStatus.RESTORED, branch.getStatus());
    }

    @Test
    void restore_differentRefundId_throws() {
        OrderCoupon oc = reserved();
        oc.markUsed();
        oc.restore("R1");
        assertThrows(AppException.class, () -> oc.restore("R2"));
    }

    @Test
    void creationCancelled_lateTryRejected() {
        OrderCoupon oc = reserved();
        oc.markCreationCancelled("ORDER_CREATION_ABORTED");
        assertTrue(oc.isCreationCancelled());
        assertThrows(AppException.class, oc::markCreationConfirmed);
        assertThrows(AppException.class, oc::markUsed);
    }
}
