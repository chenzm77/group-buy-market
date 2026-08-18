package com.github.chenzm77.marketing.app.service;

import com.github.chenzm77.marketing.api.dto.TryReserveOrderCouponRequestDTO;
import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;
import com.github.chenzm77.marketing.domain.coupon.repository.UserCouponRepository;
import com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate.OrderCoupon;
import com.github.chenzm77.marketing.domain.ordercoupon.repository.OrderCouponRepository;
import com.github.chenzm77.marketing.types.common.Constants;
import com.github.chenzm77.marketing.types.exception.AppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class MarketingApplicationServiceTccTest {

    private final OrderCouponRepository orderCoupons = mock(OrderCouponRepository.class);
    private final UserCouponRepository userCoupons = mock(UserCouponRepository.class);
    private MarketingApplicationService service;

    @BeforeEach
    void setUp() {
        reset(orderCoupons, userCoupons);
        service = new MarketingApplicationService();
        ReflectionTestUtils.setField(service, "orderCouponRepository", orderCoupons);
        ReflectionTestUtils.setField(service, "userCouponRepository", userCoupons);
    }

    @Test
    void confirmMovesOwnedUserCouponAndBranchTogether() {
        OrderCoupon branch = branch(Constants.OrderCouponStatus.RESERVED);
        UserCoupon coupon = userCoupon(Constants.CouponStatus.RESERVING);
        when(orderCoupons.findByOrderIdForUpdate(11L)).thenReturn(branch);
        when(userCoupons.findByIdForUpdate(21L)).thenReturn(coupon);
        when(userCoupons.confirmReservationCas(21L, 11L, 7L)).thenReturn(1);
        when(orderCoupons.updateStatusCasVersion(31L, Constants.OrderCouponStatus.RESERVED,
                Constants.OrderCouponStatus.ORDER_CONFIRMED, 3L)).thenReturn(1);

        service.confirmOrderCreation(11L);

        verify(userCoupons).confirmReservationCas(21L, 11L, 7L);
        verify(orderCoupons).updateStatusCasVersion(31L, Constants.OrderCouponStatus.RESERVED,
                Constants.OrderCouponStatus.ORDER_CONFIRMED, 3L);
    }

    @Test
    void useUsesOriginalBranchStatusAsCasExpectation() {
        OrderCoupon branch = branch(Constants.OrderCouponStatus.ORDER_CONFIRMED);
        UserCoupon coupon = userCoupon(Constants.CouponStatus.LOCKED);
        when(orderCoupons.findByOrderIdForUpdate(11L)).thenReturn(branch);
        when(userCoupons.findByIdForUpdate(21L)).thenReturn(coupon);
        when(userCoupons.useByOrderIdCas(21L, 11L, 7L)).thenReturn(1);
        when(orderCoupons.updateStatusCasVersion(31L, Constants.OrderCouponStatus.ORDER_CONFIRMED,
                Constants.OrderCouponStatus.USED, 3L)).thenReturn(1);

        service.useOrderCoupon(11L, 123L);

        verify(orderCoupons).updateStatusCasVersion(31L, Constants.OrderCouponStatus.ORDER_CONFIRMED,
                Constants.OrderCouponStatus.USED, 3L);
    }

    @Test
    void releaseAcceptsLockedCouponAndComputesExpiryTarget() {
        OrderCoupon branch = branch(Constants.OrderCouponStatus.ORDER_CONFIRMED);
        UserCoupon coupon = userCoupon(Constants.CouponStatus.LOCKED);
        when(orderCoupons.findByOrderIdForUpdate(11L)).thenReturn(branch);
        when(userCoupons.findByIdForUpdate(21L)).thenReturn(coupon);
        when(userCoupons.releaseReservationCas(21L, 11L, Constants.CouponStatus.AVAILABLE, 7L))
                .thenReturn(1);
        when(orderCoupons.updateStatusCasVersion(31L, Constants.OrderCouponStatus.ORDER_CONFIRMED,
                Constants.OrderCouponStatus.RELEASED, 3L)).thenReturn(1);

        service.releaseOrderCoupon(11L, "ORDER_CANCELLED");

        verify(userCoupons).releaseReservationCas(
                21L, 11L, Constants.CouponStatus.AVAILABLE, 7L);
    }

    @Test
    void userCouponCasFailureStopsBranchTransition() {
        OrderCoupon branch = branch(Constants.OrderCouponStatus.ORDER_CONFIRMED);
        UserCoupon coupon = userCoupon(Constants.CouponStatus.LOCKED);
        when(orderCoupons.findByOrderIdForUpdate(11L)).thenReturn(branch);
        when(userCoupons.findByIdForUpdate(21L)).thenReturn(coupon);
        when(userCoupons.useByOrderIdCas(21L, 11L, 7L)).thenReturn(0);

        assertThrows(AppException.class, () -> service.useOrderCoupon(11L, 123L));

        verify(orderCoupons, never()).updateStatusCasVersion(anyLong(), anyString(), anyString(), anyLong());
    }

    @Test
    void cancelWithoutTryCreatesTombstone() {
        when(orderCoupons.findByOrderIdForUpdate(11L)).thenReturn(null);

        service.cancelOrderCreation(11L);

        org.mockito.ArgumentCaptor<OrderCoupon> captor =
                org.mockito.ArgumentCaptor.forClass(OrderCoupon.class);
        verify(orderCoupons).save(captor.capture());
        assertEquals(Constants.OrderCouponStatus.CREATION_CANCELLED, captor.getValue().getStatus());
        verifyNoInteractions(userCoupons);
    }

    @Test
    void lateTryAfterTombstoneIsRejectedWithoutTouchingCoupon() {
        OrderCoupon tombstone = new OrderCoupon();
        tombstone.reserveAsNew(11L, null, null, null, null, null);
        tombstone.markCreationCancelled("ABORTED");
        when(orderCoupons.findByOrderIdForUpdate(11L)).thenReturn(tombstone);

        TryReserveOrderCouponRequestDTO request = TryReserveOrderCouponRequestDTO.builder()
                .orderId(11L).userId(41L).userCouponId(21L).spuId(51L)
                .baseAmount(1000L).expectedDiscountAmount(100L).build();

        assertThrows(AppException.class, () -> service.tryReserveOrderCoupon(request));
        verifyNoInteractions(userCoupons);
    }

    @Test
    void duplicateConfirmIsNoOp() {
        when(orderCoupons.findByOrderIdForUpdate(11L))
                .thenReturn(branch(Constants.OrderCouponStatus.ORDER_CONFIRMED));

        service.confirmOrderCreation(11L);

        verifyNoInteractions(userCoupons);
        verify(orderCoupons, never()).updateStatusCasVersion(anyLong(), anyString(), anyString(), anyLong());
    }

    private OrderCoupon branch(String status) {
        return OrderCoupon.builder()
                .id(31L).orderId(11L).userCouponId(21L).userId(41L).spuId(51L)
                .discountAmountSnapshot(100L).resourceFingerprint("fp")
                .status(status).version(3L).build();
    }

    private UserCoupon userCoupon(String status) {
        long now = System.currentTimeMillis();
        return UserCoupon.builder()
                .userCouponId(21L).userId(41L).spuId(51L).status(status)
                .reservationOrderId(11L).version(7L)
                .validFrom(now - 60_000L).validUntil(now + 60_000L).build();
    }
}
