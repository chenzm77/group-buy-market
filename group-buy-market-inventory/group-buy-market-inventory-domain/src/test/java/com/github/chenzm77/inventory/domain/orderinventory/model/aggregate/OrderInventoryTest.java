package com.github.chenzm77.inventory.domain.orderinventory.model.aggregate;

import com.github.chenzm77.inventory.types.exception.AppException;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

/** 阶段 0：OrderInventory 状态机合法/非法/重复迁移测试 */
class OrderInventoryTest {

    private OrderInventory newOi() {
        OrderInventory oi = OrderInventory.builder()
                .requestId("req-1").skuId(100L).activityId(200L).quantity(2).build();
        oi.createLockProcessing();
        return oi;
    }

    @Test
    void lockProcessingToLocked() {
        OrderInventory oi = newOi();
        assertTrue(oi.bindOrder(1L));
        assertTrue(oi.isLocked());
    }

    @Test
    void bindDifferentOrder_rejected() {
        OrderInventory oi = newOi();
        oi.bindOrder(1L);
        assertThrows(AppException.class, () -> oi.bindOrder(2L));
    }

    @Test
    void bindSameOrder_idempotent() {
        OrderInventory oi = newOi();
        oi.bindOrder(1L);
        assertFalse(oi.bindOrder(1L));
    }

    @Test
    void confirmAfterPaid() {
        OrderInventory oi = newOi();
        oi.bindOrder(1L);
        assertTrue(oi.confirmAfterPaid());
        assertTrue(oi.isConfirmed());
    }

    @Test
    void confirmedCannotRelease_throws() {
        OrderInventory oi = newOi();
        oi.bindOrder(1L);
        oi.confirmAfterPaid();
        assertThrows(AppException.class, oi::releaseAfterOrderClosed);
    }

    @Test
    void refundAfterConfirm() {
        OrderInventory oi = newOi();
        oi.bindOrder(1L);
        oi.confirmAfterPaid();
        assertTrue(oi.refundAfterRefundSuccess("refund-1"));
        assertTrue(oi.isRefunded());
    }

    @Test
    void releaseAfterLock() {
        OrderInventory oi = newOi();
        oi.bindOrder(1L);
        assertTrue(oi.releaseAfterOrderClosed());
        assertTrue(oi.isReleased());
    }

    @Test
    void ghostLockCompensate_whenExpired() throws Exception {
        OrderInventory oi = newOi();
        // 反射把 createTime 改到 10 分钟前，使其满足超时条件
        java.lang.reflect.Field f = OrderInventory.class.getDeclaredField("createTime");
        f.setAccessible(true);
        f.set(oi, Instant.now().getEpochSecond() - 600);
        assertTrue(oi.compensateGhostLock(300L));
        assertTrue(oi.isCompensated());
    }

    @Test
    void ghostLockCompensate_notExpired_noop() {
        OrderInventory oi = newOi();
        assertFalse(oi.compensateGhostLock(300L));
        assertTrue(oi.isLockProcessing());
    }

    @Test
    void confirmBeforeBind_throws() {
        OrderInventory oi = newOi();
        assertThrows(AppException.class, oi::confirmAfterPaid);
    }
}
