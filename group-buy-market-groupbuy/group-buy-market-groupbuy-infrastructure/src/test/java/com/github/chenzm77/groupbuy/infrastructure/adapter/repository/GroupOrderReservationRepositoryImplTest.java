package com.github.chenzm77.groupbuy.infrastructure.adapter.repository;

import com.github.chenzm77.groupbuy.domain.reservation.model.aggregate.GroupOrderReservation;
import com.github.chenzm77.groupbuy.infrastructure.dao.mapper.TeamMapper;
import com.github.chenzm77.groupbuy.infrastructure.dao.po.GroupOrderReservationPO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class GroupOrderReservationRepositoryImplTest {
    @Test
    void saveUsesOrderIdAsReservationIdentity() {
        TeamMapper mapper = mock(TeamMapper.class);
        GroupOrderReservationRepositoryImpl repository = new GroupOrderReservationRepositoryImpl();
        ReflectionTestUtils.setField(repository, "teamMapper", mapper);
        GroupOrderReservation reservation = new GroupOrderReservation();
        reservation.reserveAsNew(1L, 2L, 3L, 4L, "OPEN_TEAM", null, 3, 900L, "fp");

        var persisted = new GroupOrderReservationPO();
        persisted.setOrderId(1L);
        when(mapper.selectGroupOrderReservationByOrderIdForUpdate(1L)).thenReturn(persisted);
        assertEquals(1L, repository.createOrLock(reservation).getOrderId());
        var capture = org.mockito.ArgumentCaptor.forClass(GroupOrderReservationPO.class);
        verify(mapper).insertOrLockGroupOrderReservation(capture.capture());
        assertEquals(1L, capture.getValue().getOrderId());

        assertEquals(1L, reservation.getOrderId());
    }
}
