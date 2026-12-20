package com.github.chenzm77.groupbuy.app.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.groupbuy.api.dto.GroupReservationDTO;
import com.github.chenzm77.groupbuy.api.dto.TryReserveGroupSeatRequestDTO;
import com.github.chenzm77.groupbuy.api.dto.TryReserveGroupSeatResponseDTO;
import com.github.chenzm77.groupbuy.app.integration.outbound.command.CloseExpiredTeamCommand;
import com.github.chenzm77.groupbuy.app.port.ActivityStatsRepository;
import com.github.chenzm77.groupbuy.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.groupbuy.domain.reservation.model.aggregate.GroupOrderReservation;
import com.github.chenzm77.groupbuy.domain.reservation.repository.GroupOrderReservationRepository;
import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import com.github.chenzm77.groupbuy.domain.team.repository.TeamRepository;
import com.github.chenzm77.groupbuy.types.enums.ResponseCode;
import java.time.Instant;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.github.chenzm77.groupbuy.types.common.Constants.*;

@Service
@RequiredArgsConstructor
public class GroupReservationApplicationService {
    private final GroupOrderReservationRepository reservations;
    private final TeamRepository teams;
    private final ActivityStatsRepository stats;
    private final IntegrationMessagePublisher publisher;
    private final TeamRankingProjection ranking;

    @Transactional
    public TryReserveGroupSeatResponseDTO tryReserveGroupSeat(TryReserveGroupSeatRequestDTO request) {
        validate(request);
        Long orderId = request.getOrderId();
        String fingerprint = GroupOrderReservation.fingerprint(request.getUserId(), request.getSpuId(),
                request.getActivityId(), request.getGroupAction(), request.getTargetTeamId(),
                request.getTargetCount(), request.getExpireSeconds());
        var proposed = new GroupOrderReservation();
        proposed.reserveAsNew(orderId, request.getSpuId(), request.getActivityId(), request.getUserId(),
                request.getGroupAction(), request.getTargetTeamId(), request.getTargetCount(), request.getExpireSeconds(), fingerprint);

        // Try 与 Cancel 先竞争同一个订单主键，再锁队伍，最后写成员。
        var reservation = reservations.createOrLock(proposed);
        reservation.assertSameTry(fingerprint);
        boolean opened = GroupAction.OPEN_TEAM.equals(reservation.getGroupAction());
        String role = opened ? MemberRole.LEADER : MemberRole.MEMBER;
        GroupTeam team;
        if (reservation.getTeamId() != null) {
            team = teams.findById(reservation.getTeamId());
            if (team == null) throw protocolConflict(orderId);
        } else {
            if (opened) {
                team = GroupTeam.builder().activityId(request.getActivityId()).spuId(request.getSpuId())
                        .leaderUserId(request.getUserId()).targetCount(request.getTargetCount()).build();
                team.open(request.getExpireSeconds());
                teams.save(team);
            } else {
                team = teams.findByIdForUpdate(request.getTargetTeamId());
                if (team == null || !team.isForming() || team.hasExpired(Instant.now().getEpochSecond())
                        || team.getExpireTime() == null || !Objects.equals(team.getSpuId(), request.getSpuId())
                        || !Objects.equals(team.getActivityId(), request.getActivityId())) {
                    throw failure(ResponseCode.ACTIVITY_NOT_VALID, "目标团不可加入");
                }
                team.occupySeat();
                teams.update(team);
                ranking.schedule(team);
            }
            var member = TeamMember.builder().teamId(team.getId()).activityId(team.getActivityId())
                    .userId(request.getUserId()).orderId(orderId).build();
            member.init(role);
            teams.saveMember(member);
            if (reservations.bindResourcesCas(orderId, team.getId(), member.getId(), reservation.getVersion()) != 1) {
                throw protocolConflict(orderId);
            }
            reservation.attachResources(team.getId(), member.getId());
        }
        return TryReserveGroupSeatResponseDTO.builder().orderId(orderId).teamId(team.getId())
                .teamMemberId(reservation.getTeamMemberId()).role(role).status(reservation.getStatus())
                .teamExpireTime(team.getExpireTime()).build();
    }

    @Transactional
    public void confirmOrderCreation(Long orderId) {
        var reservation = reservations.findByOrderIdForUpdate(orderId);
        if (reservation == null) throw protocolConflict(orderId);
        long version = reservation.getVersion();
        if (!reservation.markConfirmed()) return;

        GroupTeam team = teams.findByIdForUpdate(reservation.getTeamId());
        TeamMember member = requirePendingMember(reservation);
        boolean opened = GroupAction.OPEN_TEAM.equals(reservation.getGroupAction());
        if (opened) {
            if (!TeamStatus.WAIT_LEADER_ORDER.equals(team.getStatus())) throw protocolConflict(orderId);
            team.toForming();
            teams.update(team);
            String key = String.valueOf(team.getId());
            publisher.publishDelay(MqTopic.GROUPBUY_COMMAND, MqTag.CLOSE_EXPIRED_TEAM,
                    new CloseExpiredTeamCommand(team.getId(), team.getExpireTime() * 1000),
                    key, MqTag.CLOSE_EXPIRED_TEAM + ":" + key, key, team.getExpireTime());
            ranking.schedule(team);
        } else if (!team.isForming()) {
            throw protocolConflict(orderId);
        }
        member.confirmOrder();
        teams.updateMember(member);
        updateDecision(reservation, version);
        stats.stageMemberConfirmed(team.getId(), team.getActivityId(), team.getSpuId(), opened);
    }

    @Transactional
    public void cancelOrderCreation(Long orderId) {
        var reservation = reservations.createOrLock(GroupOrderReservation.cancelled(orderId));
        long version = reservation.getVersion();
        if (!reservation.markCancelled("ORDER_CREATION_ABORTED")) return;

        GroupTeam team = teams.findByIdForUpdate(reservation.getTeamId());
        TeamMember member = requirePendingMember(reservation);
        team.releaseSeat(false);
        if (GroupAction.OPEN_TEAM.equals(reservation.getGroupAction())) team.cancel();
        member.cancel();
        teams.update(team);
        teams.updateMember(member);
        updateDecision(reservation, version);
        ranking.schedule(team);
    }

    public GroupReservationDTO queryGroupOrderReservation(Long orderId) {
        var reservation = reservations.findByOrderId(orderId);
        return reservation == null ? null : GroupReservationDTO.builder().teamId(reservation.getTeamId())
                .teamMemberId(reservation.getTeamMemberId()).status(reservation.getStatus()).build();
    }

    private TeamMember requirePendingMember(GroupOrderReservation reservation) {
        var member = teams.findMemberByOrderIdForUpdate(reservation.getOrderId());
        if (member == null || !Objects.equals(member.getId(), reservation.getTeamMemberId())
                || !Objects.equals(member.getTeamId(), reservation.getTeamId())
                || !MemberStatus.PENDING_ORDER.equals(member.getStatus())) {
            throw protocolConflict(reservation.getOrderId());
        }
        return member;
    }

    private void updateDecision(GroupOrderReservation reservation, long version) {
        if (reservations.updateStatusCasVersion(reservation.getOrderId(), ReservationStatus.TRIED,
                reservation.getStatus(), version) != 1) throw protocolConflict(reservation.getOrderId());
    }

    private void validate(TryReserveGroupSeatRequestDTO request) {
        if (request == null || request.getOrderId() == null || request.getUserId() == null
                || request.getSpuId() == null || request.getActivityId() == null) {
            throw failure(ResponseCode.INVALID_PARAMETER, "orderId/userId/spuId/activityId 必填");
        }
        if (GroupAction.OPEN_TEAM.equals(request.getGroupAction())) {
            if (request.getTargetTeamId() != null || request.getTargetCount() == null || request.getTargetCount() < 2
                    || (request.getExpireSeconds() != null && request.getExpireSeconds() <= 0)) {
                throw failure(ResponseCode.INVALID_PARAMETER, "开团参数不合法");
            }
        } else if (!GroupAction.JOIN_TEAM.equals(request.getGroupAction()) || request.getTargetTeamId() == null) {
            throw failure(ResponseCode.INVALID_PARAMETER, "参团必须指定目标团");
        }
    }

    private AppException protocolConflict(Long orderId) {
        return failure(ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT, "拼团分支状态不一致 orderId=" + orderId);
    }

    private AppException failure(ResponseCode code, String message) {
        return new AppException(code.getCode(), message, code.getCategory());
    }
}
