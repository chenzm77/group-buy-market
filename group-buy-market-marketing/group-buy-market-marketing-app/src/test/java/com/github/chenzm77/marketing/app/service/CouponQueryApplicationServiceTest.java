package com.github.chenzm77.marketing.app.service;

import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;
import com.github.chenzm77.marketing.domain.coupon.repository.UserCouponRepository;
import com.github.chenzm77.marketing.api.dto.PreviewCouponRequestDTO;
import com.github.chenzm77.marketing.types.common.Constants;
import com.github.chenzm77.common.exception.AppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import com.github.chenzm77.marketing.api.dto.SpuPriceContextDTO;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * v2.1 阶段 5-A/5-B：marketing previewCoupon 单测。
 * preview 只校验不改变券状态；券不可用（锁定/过期/不匹配/金额超限）给出明确错误，禁止静默按原价下单。
 */
@ExtendWith(MockitoExtension.class)
class CouponQueryApplicationServiceTest {

    @Mock private UserCouponRepository userCouponRepository;

    private CouponQueryApplicationService service;

    @BeforeEach
    void setUp() {
        service = new CouponQueryApplicationService(userCouponRepository);
    }

    private Long previewDiscount(long userId, long couponId, long spuId, long amount) {
        return service.previewCoupon(PreviewCouponRequestDTO.builder()
                .userId(userId).userCouponId(couponId).spuId(spuId).baseAmount(amount).build()).getDiscountAmount();
    }

    private UserCoupon availableCoupon() {
        long now = Instant.now().toEpochMilli();
        return UserCoupon.builder()
                .userCouponId(5L).templateId(10L).userId(1L).spuId(100L)
                .discountAmountSnapshot(200L)
                .status(Constants.CouponStatus.AVAILABLE)
                .receivedAt(now / 1000).validFrom(now - 1000).validUntil(now + 7 * 24 * 3600 * 1000L)
                .version(0L).build();
    }

    @Test
    void preview_valid_returnsDiscount() {
        when(userCouponRepository.findById(5L)).thenReturn(availableCoupon());
        Long discount = previewDiscount(1L, 5L, 100L, 1000L);
        assertEquals(Long.valueOf(200L), discount);
    }

    @Test
    void preview_ownerMismatch_rejected() {
        when(userCouponRepository.findById(5L)).thenReturn(availableCoupon());
        assertThrows(AppException.class, () -> previewDiscount(999L, 5L, 100L, 1000L));
    }

    @Test
    void preview_spuMismatch_rejected() {
        when(userCouponRepository.findById(5L)).thenReturn(availableCoupon());
        assertThrows(AppException.class, () -> previewDiscount(1L, 5L, 999L, 1000L));
    }

    @Test
    void preview_expired_rejected() {
        UserCoupon c = availableCoupon();
        c.setValidUntil(Instant.now().toEpochMilli() - 1000);
        when(userCouponRepository.findById(5L)).thenReturn(c);
        assertThrows(AppException.class, () -> previewDiscount(1L, 5L, 100L, 1000L));
    }

    @Test
    void preview_locked_rejected() {
        UserCoupon c = availableCoupon();
        c.setStatus(Constants.CouponStatus.LOCKED);
        when(userCouponRepository.findById(5L)).thenReturn(c);
        // 已被其他订单锁定：明确不可用，禁止静默按原价下单
        assertThrows(AppException.class, () -> previewDiscount(1L, 5L, 100L, 1000L));
    }

    @Test
    void preview_discountExceedsBaseAmount_rejected() {
        when(userCouponRepository.findById(5L)).thenReturn(availableCoupon());
        // 券优惠 200 > baseAmount 100
        assertThrows(AppException.class, () -> previewDiscount(1L, 5L, 100L, 100L));
    }

    @Test
    void batchUsesOneLookupAndChoosesTheLargestAffordableCouponForTheDisplayedPrice() {
        UserCoupon tooLarge = availableCoupon();
        UserCoupon usable = availableCoupon();
        usable.setUserCouponId(6L);
        usable.setDiscountAmountSnapshot(150L);
        when(userCouponRepository.findAvailableForSpus(1L, List.of(100L, 101L))).thenReturn(List.of(tooLarge, usable));
        var results = service.batchQueryBestCouponPrice(1L, List.of(
                SpuPriceContextDTO.builder().spuId(100L).groupMinPrice(200L).normalMinPrice(400L).build(),
                SpuPriceContextDTO.builder().spuId(101L).normalMinPrice(75L).build()));
        assertEquals(6L, results.getFirst().getUserCouponId());
        assertEquals(50L, results.getFirst().getGroupCouponPrice());
        assertEquals(false, results.get(1).getCouponAvailable());
        verify(userCouponRepository).findAvailableForSpus(1L, List.of(100L, 101L));
    }
}
