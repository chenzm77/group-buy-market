package com.github.chenzm77.groupbuy.infrastructure.adapter.repository;

import com.github.chenzm77.groupbuy.domain.reservation.model.aggregate.GroupOrderReservation;
import com.github.chenzm77.groupbuy.infrastructure.dao.mapper.TeamMapper;
import com.github.chenzm77.groupbuy.infrastructure.dao.po.GroupOrderReservationPO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

class GroupOrderReservationRepositoryImplTest {
    @Test
    void savePropagatesGeneratedId() {
        TeamMapper mapper = mock(TeamMapper.class);
        GroupOrderReservationRepositoryImpl repository = new GroupOrderReservationRepositoryImpl();
        ReflectionTestUtils.setField(repository, "teamMapper", mapper);
        doAnswer(call -> { call.<GroupOrderReservationPO>getArgument(0).setId(301L); return null; })
                .when(mapper).insertGroupOrderReservation(any(GroupOrderReservationPO.class));
        GroupOrderReservation reservation = new GroupOrderReservation();
        reservation.reserveAsNew(1L, 2L, 3L, 4L, "OPEN_TEAM", null, 3, 900L, "fp");

        repository.save(reservation);

        assertEquals(301L, reservation.getId());
    }
}
