package com.github.chenzm77.marketing.domain.coupon.model.aggregate;

import com.github.chenzm77.marketing.types.common.Constants;
import com.github.chenzm77.marketing.types.exception.AppException;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

/** 阶段 4：用户券状态机（AVAILABLE→RESERVING→LOCKED→USED；旁支 EXPIRED；退款恢复） */
class UserCouponTest {

    private UserCoupon newCoupon() {
        long now = Instant.now().toEpochMilli();
        return UserCoupon.builder()
                .userCouponId(1L).templateId(10L).userId(100L).spuId(200L)
                .discountAmountSnapshot(1000L)
                .status(Constants.CouponStatus.AVAILABLE)
                .receivedAt(now / 1000).validFrom(now - 1000).validUntil(now + 7 * 24 * 3600 * 1000L)
                .version(0L).build();
    }

    @Test
    void reserve_goesReserving() {
        UserCoupon c = newCoupon();
        assertTrue(c.reserve("req-1", Instant.now().toEpochMilli() + 300000));
        assertTrue(c.isReserving());
    }

    @Test
    void bindOrder_goesLocked() {
        UserCoupon c = newCoupon();
        c.reserve("req-1", Instant.now().toEpochMilli() + 300000);
        assertTrue(c.bindOrder(1L));
        assertTrue(c.isLocked());
    }

    @Test
    void bindDifferentOrder_rejected() {
        UserCoupon c = newCoupon();
        c.reserve("req-1", Instant.now().toEpochMilli() + 300000);
        c.bindOrder(1L);
        assertThrows(AppException.class, () -> c.bindOrder(2L));
    }

    @Test
    void use_afterLocked() {
        UserCoupon c = newCoupon();
        c.reserve("req-1", Instant.now().toEpochMilli() + 300000);
        c.bindOrder(1L);
        assertTrue(c.use(1L));
        assertTrue(c.isUsed());
    }

    @Test
    void release_lockedToAvailable() {
        UserCoupon c = newCoupon();
        c.reserve("req-1", Instant.now().toEpochMilli() + 300000);
        c.bindOrder(1L);
        assertTrue(c.release("USER_CANCEL"));
        assertTrue(c.isAvailable());
    }

    @Test
    void restore_usedToAvailable() {
        UserCoupon c = newCoupon();
        c.reserve("req-1", Instant.now().toEpochMilli() + 300000);
        c.bindOrder(1L);
        c.use(1L);
        assertTrue(c.restoreByRefund("refund-1"));
        assertTrue(c.isAvailable());
    }

    @Test
    void expiredCoupon_cannotReserve() {
        UserCoupon c = newCoupon();
        c.setValidUntil(Instant.now().toEpochMilli() - 1000); // 已过期
        assertFalse(c.reserve("req-1", Instant.now().toEpochMilli() + 300000));
    }
}
