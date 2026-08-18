package com.github.chenzm77.groupbuy.app.service;

import com.github.chenzm77.groupbuy.api.dto.*;
import com.github.chenzm77.groupbuy.domain.event.DomainEventPublisher;
import com.github.chenzm77.groupbuy.domain.event.TeamCreatedEvent;
import com.github.chenzm77.groupbuy.domain.event.TeamClosedEvent;
import com.github.chenzm77.groupbuy.domain.event.TeamJoinedEvent;
import com.github.chenzm77.groupbuy.domain.event.TeamMemberReleasedEvent;
import com.github.chenzm77.groupbuy.domain.event.TeamSucceededEvent;
import com.github.chenzm77.groupbuy.domain.activity.model.ActivityStats;
import com.github.chenzm77.groupbuy.domain.activity.repository.ActivityStatsRepository;
import com.github.chenzm77.groupbuy.domain.ranking.repository.TeamRankingRepository;
import com.github.chenzm77.groupbuy.domain.reservation.model.aggregate.GroupOrderReservation;
import com.github.chenzm77.groupbuy.domain.reservation.repository.GroupOrderReservationRepository;
import com.github.chenzm77.groupbuy.domain.service.GroupBuyDomainService;
import com.github.chenzm77.groupbuy.domain.service.model.MemberReleaseResult;
import com.github.chenzm77.groupbuy.domain.service.model.TeamCloseResult;
import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import com.github.chenzm77.groupbuy.domain.team.repository.TeamRepository;
import com.github.chenzm77.groupbuy.types.common.Constants;
import com.github.chenzm77.groupbuy.types.enums.ResponseCode;
import com.github.chenzm77.groupbuy.types.exception.AppException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
public class GroupBuyApplicationService {

    @Resource
    private GroupBuyDomainService groupBuyDomainService;
    @Resource
    private GroupOrderReservationRepository reservationRepository;
    @Resource
    private TeamRepository teamRepository;
    @Resource
    private DomainEventPublisher domainEventPublisher;
    @Resource
    private ActivityStatsRepository activityStatsRepository;
    @Resource
    private TeamRankingRepository teamRankingRepository;

    public ShopDetailGroupResponseDTO serveForShopDetail(ShopDetailGroupRequestDTO request) {
        Long activityId = request == null ? null : request.getActivityId();
        if (activityId == null) return null;

        ActivityStats stats = activityStatsRepository.queryByActivityId(activityId);
        int successTeamCount;
        int successMemberCount;
        int activeTeamCount;
        int joinedMemberCount;
        Long spuId = null;
        if (stats != null) {
            successTeamCount = valueOrZero(stats.getSuccessTeamCount());
            successMemberCount = valueOrZero(stats.getSuccessMemberCount());
            activeTeamCount = valueOrZero(stats.getActiveTeamCount());
            joinedMemberCount = valueOrZero(stats.getJoinedMemberCount());
            spuId = stats.getSpuId();
        } else {
            Map<String, Object> raw = teamRepository.getActivityGroupStats(activityId);
            successTeamCount = toInt(raw.get("successTeamCount"));
            successMemberCount = toInt(raw.get("successPeopleCount"));
            activeTeamCount = 0;
            joinedMemberCount = 0;
        }
        List<Long> teamIds = teamRankingRepository.getTopTeamIds(activityId, 10);
        List<TeamDTO> teams = teamRepository.findByIds(teamIds).stream()
                .map(this::toTeamDTO).collect(Collectors.toList());
        return ShopDetailGroupResponseDTO.builder().activityId(activityId).spuId(spuId)
                .successTeamCount(successTeamCount).successMemberCount(successMemberCount)
                .activeTeamCount(activeTeamCount).joinedMemberCount(joinedMemberCount)
                .topWaitingTeams(teams).build();
    }

    @Transactional
    public void memberPaid(GroupMemberPaidCommandDTO request) {
        GroupTeam team = groupBuyDomainService.memberPaid(resolveMember(request.getOrderId()).getId());
        if (team == null) return;
        if (team.isSuccess()) {
            teamRankingRepository.removeTeam(team.getActivityId(), team.getId());
            List<Long> orderIds = team.getMembers() == null ? java.util.Collections.emptyList()
                    : team.getMembers().stream().filter(m -> m.getOrderId() != null)
                    .map(TeamMember::getOrderId).collect(Collectors.toList());
            domainEventPublisher.publish(new TeamSucceededEvent(team.getId(), team.getActivityId(),
                    team.getSpuId(), team.getTargetCount(), orderIds, Instant.now().toEpochMilli()));
        } else {
            teamRankingRepository.decrementScore(team.getActivityId(), team.getId());
        }
    }

    @Transactional
    public void cancelMember(CancelGroupMemberCommandDTO request) {
        publishMemberRelease(groupBuyDomainService.cancelMember(resolveMember(request.getOrderId()).getId()));
    }

    @Transactional
    public void refundMember(RefundGroupMemberCommandDTO request) {
        MemberReleaseResult result = groupBuyDomainService.refundMember(request.getRefundId(),
                resolveMember(request.getOrderId()).getId());
        if (result != null && result.isSeatReleasedBeforeSuccess()) {
            teamRankingRepository.incrementScore(result.getTeam().getActivityId(), result.getTeam().getId());
            publishMemberRelease(result);
        }
    }

    @Transactional
    public GroupTeam closeTimeoutTeam(CloseTimeoutTeamCommandDTO request) {
        if (request.getExpectedExpireAt() != null
                && Instant.now().toEpochMilli() < request.getExpectedExpireAt()) return null;
        TeamCloseResult result = closeTimeoutTeamInternal(request.getTeamId());
        return result == null ? null : result.getTeam();
    }

    @Transactional
    public void scanExpiredTeams() {
        long now = Instant.now().getEpochSecond();
        for (Long teamId : groupBuyDomainService.findExpiredTeamIds(now)) {
            closeTimeoutTeamInternal(teamId);
        }
    }

    // ===== v2.1 创建订单 TCC 分支：orderId 是参与者唯一业务键 =====

    @Transactional
    public TryReserveGroupSeatResponseDTO tryReserveGroupSeat(TryReserveGroupSeatRequestDTO request) {
        validateTryRequest(request);
        String fingerprint = groupFingerprint(request);
        GroupOrderReservation existing = reservationRepository.findByOrderIdForUpdate(request.getOrderId());
        if (existing != null) return existingTryResult(existing, fingerprint);

        GroupOrderReservation reservation = new GroupOrderReservation();
        reservation.reserveAsNew(request.getOrderId(), request.getSpuId(), request.getActivityId(),
                request.getUserId(), request.getGroupAction(), request.getTargetTeamId(),
                request.getTargetCount(), request.getExpireSeconds(), fingerprint);
        // 分支行是 Try/Cancel 的本地门闩。取消消息并发到达时会等待本事务。
        reservationRepository.save(reservation);

        GroupTeam team;
        TeamMember member;
        if (Constants.GroupAction.OPEN_TEAM.equals(request.getGroupAction())) {
            team = createHiddenTeam(request);
            member = createPendingMember(team, request, Constants.MemberRole.LEADER);
        } else {
            team = occupyExistingTeam(request);
            member = createPendingMember(team, request, Constants.MemberRole.MEMBER);
        }

        int bound = reservationRepository.bindResourcesCas(
                reservation.getId(), team.getId(), member.getId(), reservation.getVersion());
        if (bound != 1) throw protocolConflict(request.getOrderId(), "回填 team/member 标识失败");
        reservation.attachResources(team.getId(), member.getId());
        return toTryResponse(reservation);
    }

    @Transactional
    public void confirmOrderCreation(Long orderId) {
        GroupOrderReservation reservation = requireReservationForUpdate(orderId);
        if (reservation.isConfirmed()) return;
        if (reservation.isCancelled()) throw protocolConflict(orderId, "已取消分支不能 Confirm");

        TeamMember member = requirePendingMember(reservation);
        GroupTeam team = requireTeamForUpdate(reservation);
        if (teamRepository.casUpdateMemberStatus(member.getId(), orderId,
                Constants.MemberStatus.PENDING_ORDER, Constants.MemberStatus.WAIT_PAY,
                member.getVersion()) != 1) {
            throw protocolConflict(orderId, "成员 PENDING_ORDER→WAIT_PAY 失败");
        }

        if (Constants.GroupAction.OPEN_TEAM.equals(reservation.getGroupAction())) {
            long expireSeconds = effectiveExpireSeconds(reservation.getExpireSeconds());
            long expireAt = Instant.now().getEpochSecond() + expireSeconds;
            if (teamRepository.confirmLeaderTeam(team.getId(), expireAt, team.getVersion()) != 1) {
                throw protocolConflict(orderId, "临时团 WAIT_LEADER_ORDER→FORMING 失败");
            }
            domainEventPublisher.publish(new TeamCreatedEvent(team.getId(), team.getActivityId(),
                    team.getSpuId(), team.getLeaderUserId(), team.getTargetCount(), team.getLockedCount(),
                    expireAt * 1000L, Instant.now().toEpochMilli()));
            domainEventPublisher.sendDelayCommand(Constants.MqTopic.GROUPBUY_COMMAND,
                    Constants.MqTag.CLOSE_EXPIRED_TEAM,
                    CloseTimeoutTeamCommandDTO.builder()
                            .teamId(team.getId()).expectedExpireAt(expireAt * 1000L).build(),
                    (int) expireSeconds);
        } else {
            if (!Constants.TeamStatus.FORMING.equals(team.getStatus())) {
                throw protocolConflict(orderId, "参团 Confirm 时目标团已不可用");
            }
            int remaining = Math.max(0, team.getTargetCount() - team.getLockedCount());
            domainEventPublisher.publish(new TeamJoinedEvent(team.getId(), member.getId(),
                    team.getActivityId(), team.getSpuId(), member.getUserId(),
                    team.getLockedCount(), remaining, Instant.now().toEpochMilli()));
        }

        long fromVersion = reservation.getVersion();
        reservation.markConfirmed();
        if (reservationRepository.updateStatusCasVersion(reservation.getId(),
                Constants.ReservationStatus.TRIED, Constants.ReservationStatus.CONFIRMED,
                fromVersion) != 1) {
            throw protocolConflict(orderId, "Reservation TRIED→CONFIRMED 失败");
        }
    }

    @Transactional
    public void cancelOrderCreation(Long orderId) {
        GroupOrderReservation reservation = reservationRepository.findByOrderIdForUpdate(orderId);
        if (reservation == null) {
            insertCancelTombstone(orderId);
            return;
        }
        if (reservation.isCancelled()) return;
        if (reservation.isConfirmed()) throw protocolConflict(orderId, "已确认分支不能按创建失败 Cancel");

        TeamMember member = requirePendingMember(reservation);
        GroupTeam team = requireTeamForUpdate(reservation);
        if (teamRepository.casUpdateMemberStatus(member.getId(), orderId,
                Constants.MemberStatus.PENDING_ORDER, Constants.MemberStatus.CANCELED,
                member.getVersion()) != 1) {
            throw protocolConflict(orderId, "取消成员占位失败");
        }
        if (Constants.GroupAction.OPEN_TEAM.equals(reservation.getGroupAction())) {
            if (teamRepository.cancelLeaderTeam(team.getId(), team.getVersion()) != 1) {
                throw protocolConflict(orderId, "取消临时团失败");
            }
        } else if (teamRepository.releaseSeatForOrder(team.getId(), team.getVersion()) != 1) {
            throw protocolConflict(orderId, "释放参团团位失败");
        }

        long fromVersion = reservation.getVersion();
        reservation.markCancelled("ORDER_CREATION_ABORTED");
        if (reservationRepository.updateStatusCasVersion(reservation.getId(),
                Constants.ReservationStatus.TRIED, Constants.ReservationStatus.CANCELLED,
                fromVersion) != 1) {
            throw protocolConflict(orderId, "Reservation TRIED→CANCELLED 失败");
        }
    }

    public GroupReservationDTO queryGroupOrderReservation(Long orderId) {
        GroupOrderReservation reservation = reservationRepository.findByOrderId(orderId);
        if (reservation == null) return null;
        return GroupReservationDTO.builder().teamId(reservation.getTeamId())
                .teamMemberId(reservation.getTeamMemberId()).status(reservation.getStatus()).build();
    }

    private GroupTeam createHiddenTeam(TryReserveGroupSeatRequestDTO request) {
        GroupTeam team = GroupTeam.builder().activityId(request.getActivityId()).spuId(request.getSpuId())
                .leaderUserId(request.getUserId()).targetCount(request.getTargetCount()).build();
        team.open(request.getExpireSeconds());
        team.setExpireTime(null);
        teamRepository.save(team);
        if (team.getId() == null) throw protocolConflict(request.getOrderId(), "创建临时团未返回 teamId");
        return team;
    }

    private GroupTeam occupyExistingTeam(TryReserveGroupSeatRequestDTO request) {
        GroupTeam team = teamRepository.findByIdForUpdate(request.getTargetTeamId());
        long now = Instant.now().getEpochSecond();
        if (team == null || !team.isJoinable() || team.getExpireTime() == null || team.getExpireTime() <= now
                || !Objects.equals(team.getSpuId(), request.getSpuId())
                || !Objects.equals(team.getActivityId(), request.getActivityId())) {
            throw new AppException(ResponseCode.ACTIVITY_NOT_VALID.getCode(), "目标团不可加入");
        }
        if (teamRepository.casOccupySeatForOrder(team.getId(), team.getTargetCount(), team.getVersion()) != 1) {
            throw new AppException(ResponseCode.TEAM_FULL.getCode(), "团位占用失败或团已满");
        }
        team.setLockedCount(team.getLockedCount() + 1);
        team.setVersion(team.getVersion() + 1);
        return team;
    }

    private TeamMember createPendingMember(GroupTeam team, TryReserveGroupSeatRequestDTO request, String role) {
        TeamMember member = TeamMember.builder().teamId(team.getId()).activityId(request.getActivityId())
                .userId(request.getUserId()).orderId(request.getOrderId()).build();
        member.init(role);
        teamRepository.saveMember(member);
        if (member.getId() == null) throw protocolConflict(request.getOrderId(), "创建团成员未返回 teamMemberId");
        return member;
    }

    private TryReserveGroupSeatResponseDTO existingTryResult(GroupOrderReservation reservation, String fingerprint) {
        if (reservation.isCancelled()) {
            throw protocolConflict(reservation.getOrderId(), "已存在 Cancel 墓碑，拒绝迟到 Try");
        }
        if (!Objects.equals(reservation.getResourceFingerprint(), fingerprint)) {
            throw new AppException(ResponseCode.GROUP_RESERVATION_CONFLICT.getCode(),
                    "同一 orderId 的拼团参数发生变化 orderId=" + reservation.getOrderId());
        }
        if (reservation.getTeamId() == null || reservation.getTeamMemberId() == null) {
            throw protocolConflict(reservation.getOrderId(), "Reservation 缺少 team/member 标识");
        }
        return toTryResponse(reservation);
    }

    private TryReserveGroupSeatResponseDTO toTryResponse(GroupOrderReservation reservation) {
        String role = Constants.GroupAction.OPEN_TEAM.equals(reservation.getGroupAction())
                ? Constants.MemberRole.LEADER : Constants.MemberRole.MEMBER;
        return TryReserveGroupSeatResponseDTO.builder().orderId(reservation.getOrderId())
                .teamId(reservation.getTeamId()).teamMemberId(reservation.getTeamMemberId())
                .role(role).status(reservation.getStatus()).build();
    }

    private GroupOrderReservation requireReservationForUpdate(Long orderId) {
        GroupOrderReservation reservation = reservationRepository.findByOrderIdForUpdate(orderId);
        if (reservation == null || reservation.getTeamId() == null || reservation.getTeamMemberId() == null) {
            throw protocolConflict(orderId, "无完整拼团预留记录");
        }
        return reservation;
    }

    private TeamMember requirePendingMember(GroupOrderReservation reservation) {
        TeamMember member = teamRepository.findMemberByIdForUpdate(reservation.getTeamMemberId());
        if (member == null || !Objects.equals(member.getOrderId(), reservation.getOrderId())
                || !Constants.MemberStatus.PENDING_ORDER.equals(member.getStatus())) {
            throw protocolConflict(reservation.getOrderId(), "团成员不存在、归属错误或状态不是 PENDING_ORDER");
        }
        return member;
    }

    private GroupTeam requireTeamForUpdate(GroupOrderReservation reservation) {
        GroupTeam team = teamRepository.findByIdForUpdate(reservation.getTeamId());
        if (team == null || !Objects.equals(team.getSpuId(), reservation.getSpuId())
                || !Objects.equals(team.getActivityId(), reservation.getActivityId())) {
            throw protocolConflict(reservation.getOrderId(), "团不存在或 SPU/活动归属错误");
        }
        return team;
    }

    private void insertCancelTombstone(Long orderId) {
        GroupOrderReservation tombstone = new GroupOrderReservation();
        tombstone.reserveAsNew(orderId, null, null, null, null, null, null, null, null);
        tombstone.markCancelled("ORDER_CREATION_ABORTED");
        try {
            reservationRepository.save(tombstone);
        } catch (DuplicateKeyException duplicate) {
            GroupOrderReservation winner = reservationRepository.findByOrderIdForUpdate(orderId);
            if (winner == null || !winner.isCancelled()) {
                throw protocolConflict(orderId, "空回滚与并发 Try 冲突");
            }
        }
    }

    private TeamMember resolveMember(Long orderId) {
        TeamMember member = orderId == null ? null : teamRepository.findMemberByOrderId(orderId);
        if (member == null) {
            throw new AppException(ResponseCode.MEMBER_NOT_FOUND.getCode(),
                    orderId == null ? "orderId 必填" : "orderId 未绑定团成员 orderId=" + orderId);
        }
        return member;
    }

    private void validateTryRequest(TryReserveGroupSeatRequestDTO request) {
        if (request == null || request.getOrderId() == null || request.getUserId() == null
                || request.getSpuId() == null || request.getActivityId() == null
                || request.getGroupAction() == null) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(),
                    "orderId/userId/spuId/activityId/groupAction 必填");
        }
        if (Constants.GroupAction.OPEN_TEAM.equals(request.getGroupAction())) {
            if (request.getTargetTeamId() != null || request.getTargetCount() == null
                    || request.getTargetCount() < 2) {
                throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "开团参数不合法");
            }
        } else if (Constants.GroupAction.JOIN_TEAM.equals(request.getGroupAction())) {
            if (request.getTargetTeamId() == null) {
                throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "参团必须指定 targetTeamId");
            }
        } else {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "未知 groupAction");
        }
    }

    private long effectiveExpireSeconds(Long expireSeconds) {
        return expireSeconds == null || expireSeconds <= 0 ? 900L : expireSeconds;
    }

    private String groupFingerprint(TryReserveGroupSeatRequestDTO request) {
        String canonical = "v1|userId=" + request.getUserId() + "|spuId=" + request.getSpuId()
                + "|activityId=" + request.getActivityId() + "|groupAction=" + request.getGroupAction()
                + "|targetTeamId=" + request.getTargetTeamId() + "|targetCount=" + request.getTargetCount()
                + "|expireSeconds=" + request.getExpireSeconds();
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(bytes.length * 2);
            for (byte value : bytes) result.append(String.format("%02x", value));
            return result.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private AppException protocolConflict(Long orderId, String detail) {
        return new AppException(ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                detail + " orderId=" + orderId);
    }

    private void publishMemberRelease(MemberReleaseResult result) {
        if (result == null) return;
        GroupTeam team = result.getTeam();
        TeamMember member = result.getMember();
        domainEventPublisher.publish(new TeamMemberReleasedEvent(team.getId(), member.getId(),
                team.getActivityId(), team.getSpuId(), member.getUserId(), result.getPreviousStatus(),
                team.remainingCount(), result.getReason(), Instant.now().toEpochMilli()));
    }

    private TeamCloseResult closeTimeoutTeamInternal(Long teamId) {
        TeamCloseResult result = groupBuyDomainService.closeTimeoutTeam(teamId);
        if (result == null) return null;
        GroupTeam team = result.getTeam();
        teamRankingRepository.removeTeam(team.getActivityId(), team.getId());
        domainEventPublisher.publish(new TeamClosedEvent(team.getId(), team.getActivityId(),
                team.getSpuId(), "TIMEOUT", result.getCancelOrderIds(), result.getRefundOrderIds(),
                Instant.now().toEpochMilli()));
        return result;
    }

    private TeamDTO toTeamDTO(GroupTeam team) {
        return TeamDTO.builder().teamId(team.getId()).activityId(team.getActivityId())
                .skuId(team.getSkuId()).leaderUserId(team.getLeaderUserId())
                .targetCount(team.getTargetCount()).lockedCount(team.getLockedCount())
                .paidCount(team.getPaidCount()).remainingCount(team.remainingCount())
                .status(team.getStatus()).expireTime(team.getExpireTime()).build();
    }

    private int valueOrZero(Integer value) {
        return value == null ? 0 : value;
    }

    private int toInt(Object value) {
        if (value == null) return 0;
        return value instanceof Number ? ((Number) value).intValue()
                : Integer.parseInt(value.toString());
    }
}
