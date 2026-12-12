package com.github.chenzm77.inventory.domain.orderinventory.model.aggregate;

import com.github.chenzm77.inventory.domain.orderinventory.model.entity.OrderInventoryItem;
import com.github.chenzm77.inventory.types.common.Constants;
import java.util.List;
import com.github.chenzm77.common.exception.AppException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M2：订单库存 TCC 状态机单测。
 * 覆盖 19.4：Try 幂等、创建 Confirm/Cancel、生命周期乱序、退款 locked->available、重复退款拒绝。
 */
class OrderInventoryTccTest {

    private OrderInventory reserved() {
        return OrderInventory.reserveAsNew(10001L, 100L, null,
                List.of(OrderInventoryItem.builder().skuId(201L).quantity(2).build()));
    }

    @Test
    void reserveAsNew_setsReservedAndFingerprint() {
        OrderInventory oi = reserved();
        assertEquals(Constants.OrderInventoryStatus.RESERVED, oi.getStatus());
        assertEquals(10001L, oi.getOrderId());
        assertEquals(100L, oi.getSpuId());
        // 已写入的指纹仍需与重试请求匹配。
        assertEquals("eb9db7b73354d8a356c14f196105dec416babf60dd4b2b48dafc815c04926c2e", oi.getResourceFingerprint());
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
    void refund_soldToRefunded_idempotentSameRefundNo() {
        OrderInventory oi = reserved();
        oi.markOrderSold();
        assertTrue(oi.refund("R1"));
        assertEquals(Constants.OrderInventoryStatus.REFUNDED, oi.getStatus());
        assertEquals("R1", oi.getRefundNo());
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
    void refund_differentRefundNo_throws() {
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
        assertThrows(AppException.class, () -> oi.statusForRepeatedTry(oi.getResourceFingerprint()));
        assertThrows(AppException.class, oi::markCreationConfirmed);
        assertThrows(AppException.class, oi::markOrderSold);
    }
}
