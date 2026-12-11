package com.github.chenzm77.marketing.app.service;

import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;
import com.github.chenzm77.marketing.domain.coupon.repository.UserCouponRepository;
import com.github.chenzm77.marketing.domain.ordercoupon.model.aggregate.OrderCoupon;
import com.github.chenzm77.marketing.domain.ordercoupon.repository.OrderCouponRepository;
import com.github.chenzm77.marketing.api.dto.TryReserveOrderCouponRequestDTO;
import com.github.chenzm77.marketing.types.common.Constants;
import com.github.chenzm77.common.exception.AppException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class OrderCouponApplicationServiceTest {
    private final OrderCouponRepository orderCoupons = mock(OrderCouponRepository.class);
    private final UserCouponRepository userCoupons = mock(UserCouponRepository.class);
    private final OrderCouponApplicationService service = new OrderCouponApplicationService(userCoupons, orderCoupons);

    @Test
    void confirmMovesOwnedUserCouponAndBranchTogether() {
        OrderCoupon branch = branch(Constants.OrderCouponStatus.RESERVED);
        UserCoupon coupon = userCoupon(Constants.CouponStatus.RESERVING);
        when(orderCoupons.findByOrderIdForUpdate(11L)).thenReturn(branch);
        when(userCoupons.findByIdForUpdate(21L)).thenReturn(coupon);
        when(userCoupons.confirmReservationCas(21L, 11L, 7L)).thenReturn(1);
        when(orderCoupons.updateStatus(branch, Constants.OrderCouponStatus.RESERVED)).thenReturn(1);

        service.confirmOrderCreation(11L);

        verify(userCoupons).confirmReservationCas(21L, 11L, 7L);
        verify(orderCoupons).updateStatus(branch, Constants.OrderCouponStatus.RESERVED);
    }

    @Test
    void cancelWithoutTryCreatesTombstone() {
        when(orderCoupons.createOrLock(any())).thenAnswer(call -> call.getArgument(0));

        service.cancelOrderCreation(11L);

        org.mockito.ArgumentCaptor<OrderCoupon> captor = org.mockito.ArgumentCaptor.forClass(OrderCoupon.class);
        verify(orderCoupons).createOrLock(captor.capture());
        assertEquals(Constants.OrderCouponStatus.CREATION_CANCELLED, captor.getValue().getStatus());
        verifyNoInteractions(userCoupons);
    }

    @Test
    void lateTryAfterTombstoneIsRejectedWithoutTouchingCoupon() {
        OrderCoupon tombstone = new OrderCoupon();
        tombstone.reserveAsNew(11L, null, null, null, null, null);
        tombstone.markCreationCancelled("ABORTED");
        when(orderCoupons.createOrLock(any())).thenReturn(tombstone);

        TryReserveOrderCouponRequestDTO command = TryReserveOrderCouponRequestDTO.builder()
                .orderId(11L).userId(41L).userCouponId(21L).spuId(51L)
                .baseAmount(1000L).expectedDiscountAmount(100L).build();

        assertThrows(AppException.class, () -> service.tryReserveOrderCoupon(command));
        verifyNoInteractions(userCoupons);
    }

    @Test
    void missingBranchForAPaidOrderMustNotAcknowledgeTheUseCommand() {
        assertThrows(AppException.class, () -> service.useOrderCoupon(11L));
        verifyNoInteractions(userCoupons);
    }

    private OrderCoupon branch(String status) {
        return OrderCoupon.builder().orderId(11L).userCouponId(21L)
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
