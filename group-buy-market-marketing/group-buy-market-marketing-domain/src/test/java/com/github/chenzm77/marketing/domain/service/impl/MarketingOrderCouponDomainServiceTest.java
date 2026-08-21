package com.github.chenzm77.marketing.domain.service.impl;

import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;
import com.github.chenzm77.marketing.domain.coupon.repository.UserCouponRepository;
import com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate.OrderCoupon;
import com.github.chenzm77.marketing.domain.ordercoupon.repository.OrderCouponRepository;
import com.github.chenzm77.marketing.domain.service.model.OrderCouponReservationCommand;
import com.github.chenzm77.marketing.types.common.Constants;
import com.github.chenzm77.marketing.types.exception.AppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class MarketingOrderCouponDomainServiceTest {
    private final OrderCouponRepository orderCoupons = mock(OrderCouponRepository.class);
    private final UserCouponRepository userCoupons = mock(UserCouponRepository.class);
    private MarketingDomainServiceImpl service;

    @BeforeEach
    void setUp() {
        reset(orderCoupons, userCoupons);
        service = new MarketingDomainServiceImpl();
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
    void cancelWithoutTryCreatesTombstone() {
        when(orderCoupons.findByOrderIdForUpdate(11L)).thenReturn(null);
        when(orderCoupons.saveIfAbsent(any())).thenReturn(true);

        service.cancelOrderCreation(11L);

        org.mockito.ArgumentCaptor<OrderCoupon> captor = org.mockito.ArgumentCaptor.forClass(OrderCoupon.class);
        verify(orderCoupons).saveIfAbsent(captor.capture());
        assertEquals(Constants.OrderCouponStatus.CREATION_CANCELLED, captor.getValue().getStatus());
        verifyNoInteractions(userCoupons);
    }

    @Test
    void lateTryAfterTombstoneIsRejectedWithoutTouchingCoupon() {
        OrderCoupon tombstone = new OrderCoupon();
        tombstone.reserveAsNew(11L, null, null, null, null, null);
        tombstone.markCreationCancelled("ABORTED");
        when(orderCoupons.findByOrderIdForUpdate(11L)).thenReturn(tombstone);

        OrderCouponReservationCommand command = OrderCouponReservationCommand.builder()
                .orderId(11L).userId(41L).userCouponId(21L).spuId(51L)
                .baseAmount(1000L).expectedDiscountAmount(100L).build();

        assertThrows(AppException.class, () -> service.tryReserveOrderCoupon(command));
        verifyNoInteractions(userCoupons);
    }

    private OrderCoupon branch(String status) {
        return OrderCoupon.builder().id(31L).orderId(11L).userCouponId(21L)
                .userId(41L).spuId(51L).discountAmountSnapshot(100L)
                .resourceFingerprint("fp").status(status).version(3L).build();
    }

    private UserCoupon userCoupon(String status) {
        long now = System.currentTimeMillis();
        return UserCoupon.builder().userCouponId(21L).userId(41L).spuId(51L).status(status)
                .reservationOrderId(11L).version(7L).validFrom(now - 60_000L)
                .validUntil(now + 60_000L).build();
    }
}
