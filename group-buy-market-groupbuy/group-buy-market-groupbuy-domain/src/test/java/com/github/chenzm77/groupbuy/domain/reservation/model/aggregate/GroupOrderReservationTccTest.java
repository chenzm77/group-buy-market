package com.github.chenzm77.groupbuy.domain.reservation.model.aggregate;

import com.github.chenzm77.groupbuy.types.common.Constants;
import com.github.chenzm77.groupbuy.types.exception.AppException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** M4：拼团预留 TCC 状态机单测（19.6：Try/Confirm/Cancel 幂等、墓碑拒迟到） */
class GroupOrderReservationTccTest {

    private GroupOrderReservation tried() {
        GroupOrderReservation r = new GroupOrderReservation();
        r.reserveAsNew(10001L, 100L, 300L, 1L, Constants.GroupAction.OPEN_TEAM, null, 3, 900L, "fp-1");
        return r;
    }

    @Test
    void reserveAsNew_setsTried() {
        GroupOrderReservation r = tried();
        assertEquals(Constants.ReservationStatus.TRIED, r.getStatus());
        assertEquals(10001L, r.getOrderId());
        assertEquals("fp-1", r.getResourceFingerprint());
    }

    @Test
    void confirm_triedToConfirmed_idempotent() {
        GroupOrderReservation r = tried();
        assertTrue(r.markConfirmed());
        assertEquals(Constants.ReservationStatus.CONFIRMED, r.getStatus());
        assertFalse(r.markConfirmed());
    }

    @Test
    void cancel_triedToCancelled_idempotent() {
        GroupOrderReservation r = tried();
        assertTrue(r.markCancelled("ORDER_CREATION_ABORTED"));
        assertEquals(Constants.ReservationStatus.CANCELLED, r.getStatus());
        assertFalse(r.markCancelled("ORDER_CREATION_ABORTED"));
    }

    @Test
    void cancelled_cannotConfirm() {
        GroupOrderReservation r = tried();
        r.markCancelled("ORDER_CREATION_ABORTED");
        assertThrows(AppException.class, r::markConfirmed);
    }

    @Test
    void confirmed_cannotCancel() {
        GroupOrderReservation r = tried();
        r.markConfirmed();
        assertThrows(AppException.class, () -> r.markCancelled("ORDER_CREATION_ABORTED"));
    }
}
