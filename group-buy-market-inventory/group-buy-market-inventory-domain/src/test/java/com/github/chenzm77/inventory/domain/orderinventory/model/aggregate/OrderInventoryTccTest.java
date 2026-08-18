package com.github.chenzm77.inventory.domain.orderinventory.model.aggregate;

import com.github.chenzm77.inventory.types.common.Constants;
import com.github.chenzm77.inventory.types.exception.AppException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M2：订单库存 TCC 状态机单测。
 * 覆盖 19.4：Try 幂等、创建 Confirm/Cancel、生命周期乱序、退款 locked->available、重复退款拒绝。
 */
class OrderInventoryTccTest {

    private OrderInventory reserved() {
        OrderInventory oi = new OrderInventory();
        oi.reserveAsNew(10001L, 100L, null, "fp-1");
        return oi;
    }

    @Test
    void reserveAsNew_setsReservedAndFingerprint() {
        OrderInventory oi = reserved();
        assertEquals(Constants.OrderInventoryStatus.RESERVED, oi.getStatus());
        assertEquals(10001L, oi.getOrderId());
        assertEquals(100L, oi.getSpuId());
        assertEquals("fp-1", oi.getResourceFingerprint());
    }

    @Test
    void creationConfirm_reservedToOrderConfirmed_idempotent() {
        OrderInventory oi = reserved();
        assertTrue(oi.markCreationConfirmed());
        assertEquals(Constants.OrderInventoryStatus.ORDER_CONFIRMED, oi.getStatus());
        // 幂等：再次确认 no-op
        assertFalse(oi.markCreationConfirmed());
    }

    @Test
    void creationCancel_reservedToCreationCancelled() {
        OrderInventory oi = reserved();
        assertTrue(oi.markCreationCancelled("ORDER_CREATION_ABORTED"));
        assertEquals(Constants.OrderInventoryStatus.CREATION_CANCELLED, oi.getStatus());
        assertFalse(oi.markCreationCancelled("ORDER_CREATION_ABORTED"));
    }

    @Test
    void sold_fromReservedOrOrderConfirmed() {
        OrderInventory fromReserved = reserved();
        assertTrue(fromReserved.markOrderSold());
        assertEquals(Constants.OrderInventoryStatus.SOLD, fromReserved.getStatus());
        assertFalse(fromReserved.markOrderSold());

        OrderInventory fromConfirmed = reserved();
        fromConfirmed.markCreationConfirmed();
        assertTrue(fromConfirmed.markOrderSold());
    }

    @Test
    void release_fromReserved_releases() {
        OrderInventory oi = reserved();
        assertTrue(oi.release("USER_CANCEL"));
        assertEquals(Constants.OrderInventoryStatus.RELEASED, oi.getStatus());
        assertFalse(oi.release("USER_CANCEL"));
    }

    @Test
    void release_sold_throws() {
        OrderInventory oi = reserved();
        oi.markOrderSold();
        assertThrows(AppException.class, () -> oi.release("USER_CANCEL"));
    }

    @Test
    void refund_soldToRefunded_idempotentSameRefundId() {
        OrderInventory oi = reserved();
        oi.markOrderSold();
        assertTrue(oi.refund("R1"));
        assertEquals(Constants.OrderInventoryStatus.REFUNDED, oi.getStatus());
        assertEquals("R1", oi.getRefundId());
        assertFalse(oi.refund("R1"));
    }

    @Test
    void refund_reservedOrOrderConfirmed_supportsLockedToAvailable() {
        // 拼团支付未成团：RESERVED/ORDER_CONFIRMED 退款从 locked 回 available 属正常分支
        OrderInventory reservedOi = reserved();
        assertTrue(reservedOi.refund("R1"));
        assertEquals(Constants.OrderInventoryStatus.REFUNDED, reservedOi.getStatus());

        OrderInventory confirmedOi = reserved();
        confirmedOi.markCreationConfirmed();
        assertTrue(confirmedOi.refund("R2"));
    }

    @Test
    void refund_differentRefundId_throws() {
        OrderInventory oi = reserved();
        oi.markOrderSold();
        oi.refund("R1");
        assertThrows(AppException.class, () -> oi.refund("R2"));
    }

    @Test
    void creationCancelled_lateTryRejectedByProtocol() {
        OrderInventory oi = reserved();
        oi.markCreationCancelled("ORDER_CREATION_ABORTED");
        assertTrue(oi.isCreationCancelled());
        // 墓碑拒绝迟到 Try：不得再从墓碑卖出/确认
        assertThrows(AppException.class, oi::markCreationConfirmed);
        assertThrows(AppException.class, oi::markOrderSold);
    }
}
