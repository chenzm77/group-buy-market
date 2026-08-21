package com.github.chenzm77.groupbuy.domain.service.impl;

import com.github.chenzm77.groupbuy.domain.reservation.model.aggregate.GroupOrderReservation;
import com.github.chenzm77.groupbuy.domain.reservation.repository.GroupOrderReservationRepository;
import com.github.chenzm77.groupbuy.domain.service.model.command.ConfirmResult;
import com.github.chenzm77.groupbuy.domain.service.model.command.TryReserveCommand;
import com.github.chenzm77.groupbuy.domain.service.model.command.TryReserveResult;
import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import com.github.chenzm77.groupbuy.domain.team.repository.TeamRepository;
import com.github.chenzm77.groupbuy.types.common.Constants;
import com.github.chenzm77.groupbuy.types.exception.AppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * GroupBuyDomainServiceImpl 编排测试：承接重构前 GroupBuyApplicationServiceTccTest 的 TCC 业务断言。
 * 反射注入 Reservation + Team 仓储 mock，验证跨聚合编排行为不变：
 * 隐藏团创建、占位、bindResourcesCas、参团取消释放本订单团位、墓碑、迟到 Try 拒绝、Confirm 联合状态流转。
 */
@ExtendWith(MockitoExtension.class)
class GroupBuyDomainServiceImplTest {

    @Mock private GroupOrderReservationRepository reservations;
    @Mock private TeamRepository teams;
    private GroupBuyDomainServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new GroupBuyDomainServiceImpl();
        ReflectionTestUtils.setField(service, "reservationRepository", reservations);
        ReflectionTestUtils.setField(service, "teamRepository", teams);
    }

    @Test
    void openTryCreatesHiddenTeamMemberAndBindsIds() {
        when(reservations.findByOrderIdForUpdate(11L)).thenReturn(null);
        doAnswer(call -> { call.<GroupOrderReservation>getArgument(0).setId(31L); return null; })
                .when(reservations).save(any(GroupOrderReservation.class));
        doAnswer(call -> { call.<GroupTeam>getArgument(0).setId(41L); return null; })
                .when(teams).save(any(GroupTeam.class));
        doAnswer(call -> { call.<TeamMember>getArgument(0).setId(51L); return null; })
                .when(teams).saveMember(any(TeamMember.class));
        when(reservations.bindResourcesCas(31L, 41L, 51L, 0L)).thenReturn(1);

        TryReserveResult result = service.tryReserveGroupSeat(openCommand());

        assertEquals(41L, result.getTeamId());
        assertEquals(51L, result.getTeamMemberId());
        assertEquals(Constants.MemberRole.LEADER, result.getRole());
        ArgumentCaptor<GroupTeam> team = ArgumentCaptor.forClass(GroupTeam.class);
        verify(teams).save(team.capture());
        assertEquals(Constants.TeamStatus.WAIT_LEADER_ORDER, team.getValue().getStatus());
        assertNull(team.getValue().getExpireTime()); // 隐藏团不设到期时间
        verify(reservations).bindResourcesCas(31L, 41L, 51L, 0L);
    }

    @Test
    void openConfirmTransitionsReservationAndTeam() {
        GroupOrderReservation reservation = reservation(Constants.GroupAction.OPEN_TEAM);
        TeamMember member = member(Constants.MemberStatus.PENDING_ORDER);
        GroupTeam team = team(Constants.TeamStatus.WAIT_LEADER_ORDER, 0L, 1);
        when(reservations.findByOrderIdForUpdate(11L)).thenReturn(reservation);
        when(teams.findMemberByIdForUpdate(51L)).thenReturn(member);
        when(teams.findByIdForUpdate(41L)).thenReturn(team);
        when(teams.casUpdateMemberStatus(51L, 11L, Constants.MemberStatus.PENDING_ORDER,
                Constants.MemberStatus.WAIT_PAY, 0L)).thenReturn(1);
        when(teams.confirmLeaderTeam(eq(41L), anyLong(), eq(0L))).thenReturn(1);
        when(reservations.updateStatusCasVersion(31L, Constants.ReservationStatus.TRIED,
                Constants.ReservationStatus.CONFIRMED, 1L)).thenReturn(1);

        ConfirmResult result = service.confirmOrderCreation(11L);

        assertNotNull(result);
        assertEquals(Constants.GroupAction.OPEN_TEAM, result.getGroupAction());
        assertNotNull(result.getExpireAtEpochSecond());
        verify(teams).confirmLeaderTeam(eq(41L), anyLong(), eq(0L));
        verify(reservations).updateStatusCasVersion(31L, Constants.ReservationStatus.TRIED,
                Constants.ReservationStatus.CONFIRMED, 1L);
    }

    @Test
    void duplicateConfirmIsNoOp() {
        GroupOrderReservation reservation = reservation(Constants.GroupAction.OPEN_TEAM);
        reservation.markConfirmed();
        when(reservations.findByOrderIdForUpdate(11L)).thenReturn(reservation);

        ConfirmResult result = service.confirmOrderCreation(11L);

        assertNull(result); // 幂等 no-op
        verifyNoInteractions(teams);
    }

    @Test
    void joinCancelReleasesExactlyOneSeatAndCancelsBranch() {
        GroupOrderReservation reservation = reservation(Constants.GroupAction.JOIN_TEAM);
        TeamMember member = member(Constants.MemberStatus.PENDING_ORDER);
        GroupTeam team = team(Constants.TeamStatus.FORMING, 4L, 2);
        when(reservations.findByOrderIdForUpdate(11L)).thenReturn(reservation);
        when(teams.findMemberByIdForUpdate(51L)).thenReturn(member);
        when(teams.findByIdForUpdate(41L)).thenReturn(team);
        when(teams.casUpdateMemberStatus(51L, 11L, Constants.MemberStatus.PENDING_ORDER,
                Constants.MemberStatus.CANCELED, 0L)).thenReturn(1);
        when(teams.releaseSeatForOrder(41L, 4L)).thenReturn(1);
        when(reservations.updateStatusCasVersion(31L, Constants.ReservationStatus.TRIED,
                Constants.ReservationStatus.CANCELLED, 1L)).thenReturn(1);

        service.cancelOrderCreation(11L);

        verify(teams).releaseSeatForOrder(41L, 4L); // 只释放本订单占的一个团位
        verify(reservations).updateStatusCasVersion(31L, Constants.ReservationStatus.TRIED,
                Constants.ReservationStatus.CANCELLED, 1L);
    }

    @Test
    void cancelWithoutTryCreatesTombstone() {
        when(reservations.findByOrderIdForUpdate(11L)).thenReturn(null);

        service.cancelOrderCreation(11L);

        ArgumentCaptor<GroupOrderReservation> captor = ArgumentCaptor.forClass(GroupOrderReservation.class);
        verify(reservations).save(captor.capture());
        assertTrue(captor.getValue().isCancelled());
    }

    @Test
    void lateTryAfterTombstoneIsRejected() {
        GroupOrderReservation tombstone = new GroupOrderReservation();
        tombstone.reserveAsNew(11L, null, null, null, null, null, null, null, null);
        tombstone.markCancelled("ABORTED");
        when(reservations.findByOrderIdForUpdate(11L)).thenReturn(tombstone);

        assertThrows(AppException.class, () -> service.tryReserveGroupSeat(openCommand()));
    }

    @Test
    void sameOrderIdDifferentFingerprintConflicts() {
        GroupOrderReservation existing = new GroupOrderReservation();
        existing.reserveAsNew(11L, 61L, 71L, 21L, Constants.GroupAction.OPEN_TEAM, null, 3, 900L, "other-fp");
        when(reservations.findByOrderIdForUpdate(11L)).thenReturn(existing);

        // openCommand 生成不同的 fingerprint（不同 userId 或 targetCount）
        assertThrows(AppException.class, () -> service.tryReserveGroupSeat(
                TryReserveCommand.builder().orderId(11L).userId(99L).spuId(61L).activityId(71L)
                        .groupAction(Constants.GroupAction.OPEN_TEAM).targetCount(3).expireSeconds(900L).build()));
    }

    private TryReserveCommand openCommand() {
        return TryReserveCommand.builder().orderId(11L).userId(21L).spuId(61L).activityId(71L)
                .groupAction(Constants.GroupAction.OPEN_TEAM).targetCount(3).expireSeconds(900L).build();
    }

    private GroupOrderReservation reservation(String action) {
        return GroupOrderReservation.builder().id(31L).orderId(11L).spuId(61L).activityId(71L)
                .userId(21L).groupAction(action).teamId(41L).teamMemberId(51L)
                .resourceFingerprint("fp").status(Constants.ReservationStatus.TRIED)
                .expireSeconds(900L).version(1L).build();
    }

    private TeamMember member(String status) {
        return TeamMember.builder().id(51L).teamId(41L).activityId(71L).userId(21L)
                .orderId(11L).status(status).version(0L).build();
    }

    private GroupTeam team(String status, Long version, int lockedCount) {
        return GroupTeam.builder().id(41L).activityId(71L).spuId(61L).leaderUserId(21L)
                .targetCount(3).lockedCount(lockedCount).paidCount(0).status(status)
                .expireTime(java.time.Instant.now().getEpochSecond() + 3600).version(version).build();
    }
}
