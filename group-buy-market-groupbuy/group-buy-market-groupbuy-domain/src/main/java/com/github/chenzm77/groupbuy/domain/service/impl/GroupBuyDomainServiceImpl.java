package com.github.chenzm77.groupbuy.domain.service.impl;

import com.github.chenzm77.groupbuy.domain.reservation.model.aggregate.GroupOrderReservation;
import com.github.chenzm77.groupbuy.domain.reservation.repository.GroupOrderReservationRepository;
import com.github.chenzm77.groupbuy.domain.service.GroupBuyDomainService;
import com.github.chenzm77.groupbuy.domain.service.model.MemberReleaseResult;
import com.github.chenzm77.groupbuy.domain.service.model.TeamCloseResult;
import com.github.chenzm77.groupbuy.domain.service.model.command.ConfirmResult;
import com.github.chenzm77.groupbuy.domain.service.model.command.TryReserveCommand;
import com.github.chenzm77.groupbuy.domain.service.model.command.TryReserveResult;
import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import com.github.chenzm77.groupbuy.domain.team.repository.TeamRepository;
import com.github.chenzm77.groupbuy.types.common.Constants;
import com.github.chenzm77.groupbuy.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Groupbuy 限界上下文跨聚合领域服务实现。
 * 承载 GroupOrderReservation + GroupTeam + TeamMember 的本地跨聚合编排。
 * 业务逻辑与重构前 Application 层逐行等价，仅入参从 API DTO 改为领域 Command、
 * 返回领域 Result 供 Application 维护读模型与写对外集成消息。
 * 不注入消息发布器，不依赖 Topic/Tag/Outbox。
 */
@Service
public class GroupBuyDomainServiceImpl implements GroupBuyDomainService {

    @Resource
    private TeamRepository teamRepository;

    @Resource
    private GroupOrderReservationRepository reservationRepository;

    // ===== 创建订单 TCC 分支 =====

    @Override
    public TryReserveResult tryReserveGroupSeat(TryReserveCommand request) {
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
                reservation.getOrderId(), team.getId(), member.getId(), reservation.getVersion());
        if (bound != 1) throw protocolConflict(request.getOrderId(), "回填 team/member 标识失败");
        reservation.attachResources(team.getId(), member.getId());
        return toTryResult(reservation);
    }

    @Override
    public ConfirmResult confirmOrderCreation(Long orderId) {
        GroupOrderReservation reservation = requireReservationForUpdate(orderId);
        if (reservation.isConfirmed()) return null;
        if (reservation.isCancelled()) throw protocolConflict(orderId, "已取消分支不能 Confirm");

        TeamMember member = requirePendingMember(reservation);
        GroupTeam team = requireTeamForUpdate(reservation);
        if (teamRepository.casUpdateMemberStatus(member.getId(), orderId,
                Constants.MemberStatus.PENDING_ORDER, Constants.MemberStatus.WAIT_PAY,
                member.getVersion()) != 1) {
            throw protocolConflict(orderId, "成员 PENDING_ORDER→WAIT_PAY 失败");
        }

        Long expireAtEpochSecond = null;
        if (Constants.GroupAction.OPEN_TEAM.equals(reservation.getGroupAction())) {
            long expireSeconds = effectiveExpireSeconds(reservation.getExpireSeconds());
            long expireAt = Instant.now().getEpochSecond() + expireSeconds;
            if (teamRepository.confirmLeaderTeam(team.getId(), expireAt, team.getVersion()) != 1) {
                throw protocolConflict(orderId, "临时团 WAIT_LEADER_ORDER→FORMING 失败");
            }
            expireAtEpochSecond = expireAt;
        } else {
            if (!Constants.TeamStatus.FORMING.equals(team.getStatus())) {
                throw protocolConflict(orderId, "参团 Confirm 时目标团已不可用");
            }
        }

        long fromVersion = reservation.getVersion();
        reservation.markConfirmed();
        if (reservationRepository.updateStatusCasVersion(reservation.getOrderId(),
                Constants.ReservationStatus.TRIED, Constants.ReservationStatus.CONFIRMED,
                fromVersion) != 1) {
            throw protocolConflict(orderId, "Reservation TRIED→CONFIRMED 失败");
        }
        return ConfirmResult.builder()
                .team(team).member(member)
                .groupAction(reservation.getGroupAction())
                .expireAtEpochSecond(expireAtEpochSecond)
                .build();
    }

    @Override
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
        if (reservationRepository.updateStatusCasVersion(reservation.getOrderId(),
                Constants.ReservationStatus.TRIED, Constants.ReservationStatus.CANCELLED,
                fromVersion) != 1) {
            throw protocolConflict(orderId, "Reservation TRIED→CANCELLED 失败");
        }
    }

    // ===== 团生命周期 =====

    @Override
    public List<Long> findExpiredTeamIds(long nowSeconds) {
        return teamRepository.findTimeoutTeams(nowSeconds).stream()
                .map(GroupTeam::getId)
                .collect(Collectors.toList());
    }

    @Override
    public GroupTeam memberPaid(Long teamMemberId) {
        TeamMember member = teamRepository.findMemberByIdForUpdate(teamMemberId);
        if (member == null) throw new AppException(
                ResponseCode.MEMBER_NOT_FOUND.getCode(),
                ResponseCode.MEMBER_NOT_FOUND.getInfo(),
                ResponseCode.MEMBER_NOT_FOUND.getCategory());
        if (Constants.MemberStatus.GROUPING.equals(member.getStatus())
                || Constants.MemberStatus.GROUP_SUCCESS.equals(member.getStatus())) {
            return null;
        }
        if (!Constants.MemberStatus.WAIT_PAY.equals(member.getStatus())) {
            throw new AppException(
                    ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(),
                    "只有 WAIT_PAY 成员可以支付，当前=" + member.getStatus(),
                    ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCategory());
        }
        if (teamRepository.casUpdateMemberStatus(member.getId(), member.getOrderId(),
                Constants.MemberStatus.WAIT_PAY, Constants.MemberStatus.GROUPING,
                member.getVersion()) != 1) {
            throw new AppException(
                    ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(),
                    "成员支付 CAS 失败",
                    ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCategory());
        }

        GroupTeam team = teamRepository.findByIdWithMembers(member.getTeamId());
        if (team == null) throw new AppException(
                ResponseCode.TEAM_NOT_FOUND.getCode(),
                ResponseCode.TEAM_NOT_FOUND.getInfo(),
                ResponseCode.TEAM_NOT_FOUND.getCategory());

        if (teamRepository.casMemberPaid(team.getId(), team.getTargetCount()) != 1) {
            throw new AppException(
                    ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(),
                    "团支付计数 CAS 失败",
                    ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCategory());
        }
        team = teamRepository.findByIdWithMembers(member.getTeamId()); // 刷新

        if (team.isSuccess()) {
            teamRepository.batchUpdateMemberStatus(team.getId(), Constants.MemberStatus.GROUPING, Constants.MemberStatus.GROUP_SUCCESS);
        }
        return team;
    }

    @Override
    public MemberReleaseResult cancelMember(Long teamMemberId) {
        TeamMember member = teamRepository.findMemberByIdForUpdate(teamMemberId);
        if (member == null || Constants.MemberStatus.CANCELED.equals(member.getStatus())) return null;
        if (!Constants.MemberStatus.WAIT_PAY.equals(member.getStatus())) {
            throw new AppException(
                    ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(),
                    "只有 WAIT_PAY 成员可以取消，当前=" + member.getStatus(),
                    ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCategory());
        }
        if (teamRepository.casUpdateMemberStatus(member.getId(), member.getOrderId(),
                Constants.MemberStatus.WAIT_PAY, Constants.MemberStatus.CANCELED,
                member.getVersion()) != 1) {
            throw new AppException(
                    ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(),
                    "成员取消 CAS 失败",
                    ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCategory());
        }
        if (teamRepository.releaseSeat(member.getTeamId()) != 1) {
            throw new AppException(
                    ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(),
                    "取消成员归还团位失败",
                    ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCategory());
        }
        GroupTeam team = teamRepository.findById(member.getTeamId());
        return team == null ? null : new MemberReleaseResult(team, member,
                Constants.MemberStatus.WAIT_PAY, "ORDER_CANCELLED", true);
    }

    @Override
    public MemberReleaseResult refundMember(String refundId, Long teamMemberId) {
        TeamMember member = teamRepository.findMemberByIdForUpdate(teamMemberId);
        if (member == null || Constants.MemberStatus.REFUNDED.equals(member.getStatus())) return null;
        String fromStatus = member.getStatus();
        if (!Constants.MemberStatus.GROUPING.equals(fromStatus)
                && !Constants.MemberStatus.GROUP_SUCCESS.equals(fromStatus)) {
            throw new AppException(
                    ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(),
                    "只有已支付成员可以退款，当前=" + fromStatus,
                    ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCategory());
        }
        if (teamRepository.casUpdateMemberStatus(member.getId(), member.getOrderId(), fromStatus,
                Constants.MemberStatus.REFUNDED, member.getVersion()) != 1) {
            throw new AppException(
                    ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(),
                    "成员退款 CAS 失败",
                    ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCategory());
        }

        GroupTeam team = teamRepository.findById(member.getTeamId());
        if (team == null) return null;

        if (team.isSuccess()) {
            if (teamRepository.recordRefundAfterSuccess(team.getId()) != 1) {
                throw new AppException(
                        ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(),
                        "成团后退款计数失败",
                        ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCategory());
            }
        } else {
            if (teamRepository.releasePaidSeat(team.getId()) != 1) {
                throw new AppException(
                        ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCode(),
                        "成团前退款归还团位失败",
                        ResponseCode.GROUP_RESERVATION_STATUS_INVALID.getCategory());
            }
            GroupTeam refreshed = teamRepository.findById(team.getId());
            return new MemberReleaseResult(refreshed == null ? team : refreshed, member,
                    fromStatus, "ORDER_REFUNDED:" + refundId, true);
        }
        return new MemberReleaseResult(team, member, fromStatus,
                "ORDER_REFUNDED:" + refundId, false);
    }

    @Override
    public TeamCloseResult closeTimeoutTeam(Long teamId) {
        GroupTeam locked = teamRepository.findByIdForUpdate(teamId);
        if (locked == null || !Constants.TeamStatus.FORMING.equals(locked.getStatus())) return null;
        if (teamRepository.casUpdateStatus(teamId, Constants.TeamStatus.FORMING,
                Constants.TeamStatus.FAILED_TIMEOUT) != 1) return null;

        GroupTeam team = teamRepository.findByIdWithMembers(teamId);
        if (team == null) {
            throw new AppException(
                    ResponseCode.TEAM_NOT_FOUND.getCode(),
                    "关团后无法加载团",
                    ResponseCode.TEAM_NOT_FOUND.getCategory());
        }

        List<TeamMember> members = team.getMembers();
        List<Long> cancelOrderIds = new ArrayList<>();
        List<Long> refundOrderIds = new ArrayList<>();

        // 按成员状态分类处理
        if (members != null) {
            for (TeamMember member : members) {
                String status = member.getStatus();
                if (Constants.MemberStatus.PENDING_ORDER.equals(status)) {
                    // 只占了位没下单 → 标记取消，释放占位
                    member.cancel();
                    teamRepository.updateMemberStatus(member.getId(), member.getStatus());

                } else if (Constants.MemberStatus.WAIT_PAY.equals(status)) {
                    // 下了单没付钱 → 标记取消，通知订单服务取消订单
                    member.cancel();
                    teamRepository.updateMemberStatus(member.getId(), member.getStatus());
                    if (member.getOrderId() != null) {
                        cancelOrderIds.add(member.getOrderId());
                    }

                } else if (Constants.MemberStatus.GROUPING.equals(status)) {
                    // 付了钱但团没成 → 标记退款，通知订单服务退款
                    member.refund();
                    teamRepository.updateMemberStatus(member.getId(), member.getStatus());
                    if (member.getOrderId() != null) {
                        refundOrderIds.add(member.getOrderId());
                    }

                }
            }
        }

        team.setStatus(Constants.TeamStatus.FAILED_TIMEOUT);
        return new TeamCloseResult(team, cancelOrderIds, refundOrderIds);
    }

    // ===== 对账与查询 =====

    @Override
    public List<GroupOrderReservation> findTriedReservations(long beforeSeconds, int limit) {
        return reservationRepository.findTriedBefore(beforeSeconds, limit);
    }

    @Override
    public GroupOrderReservation findReservationByOrderId(Long orderId) {
        return reservationRepository.findByOrderId(orderId);
    }

    @Override
    public TeamMember findMemberByOrderId(Long orderId) {
        return orderId == null ? null : teamRepository.findMemberByOrderId(orderId);
    }

    @Override
    public List<GroupTeam> findTeamsByIds(List<Long> teamIds) {
        return teamRepository.findByIds(teamIds);
    }

    @Override
    public java.util.Map<String, Object> getActivityGroupStats(Long activityId) {
        return teamRepository.getActivityGroupStats(activityId);
    }

    // ===================== 内部工具：TCC Try =====

    private GroupTeam createHiddenTeam(TryReserveCommand request) {
        GroupTeam team = GroupTeam.builder().activityId(request.getActivityId()).spuId(request.getSpuId())
                .leaderUserId(request.getUserId()).targetCount(request.getTargetCount()).build();
        team.open(request.getExpireSeconds());
        team.setExpireTime(null);
        teamRepository.save(team);
        if (team.getId() == null) throw protocolConflict(request.getOrderId(), "创建临时团未返回 teamId");
        return team;
    }

    private GroupTeam occupyExistingTeam(TryReserveCommand request) {
        GroupTeam team = teamRepository.findByIdForUpdate(request.getTargetTeamId());
        long now = Instant.now().getEpochSecond();
        if (team == null || !team.isJoinable() || team.getExpireTime() == null || team.getExpireTime() <= now
                || !Objects.equals(team.getSpuId(), request.getSpuId())
                || !Objects.equals(team.getActivityId(), request.getActivityId())) {
            throw new AppException(
                    ResponseCode.ACTIVITY_NOT_VALID.getCode(),
                    "目标团不可加入",
                    ResponseCode.ACTIVITY_NOT_VALID.getCategory());
        }
        if (teamRepository.casOccupySeatForOrder(team.getId(), team.getTargetCount(), team.getVersion()) != 1) {
            throw new AppException(ResponseCode.TEAM_FULL.getCode(), "团位占用失败或团已满", ResponseCode.TEAM_FULL.getCategory());
        }
        team.setLockedCount(team.getLockedCount() + 1);
        team.setVersion(team.getVersion() + 1);
        return team;
    }

    private TeamMember createPendingMember(GroupTeam team, TryReserveCommand request, String role) {
        TeamMember member = TeamMember.builder().teamId(team.getId()).activityId(request.getActivityId())
                .userId(request.getUserId()).orderId(request.getOrderId()).build();
        member.init(role);
        teamRepository.saveMember(member);
        if (member.getId() == null) throw protocolConflict(request.getOrderId(), "创建团成员未返回 teamMemberId");
        return member;
    }

    private TryReserveResult existingTryResult(GroupOrderReservation reservation, String fingerprint) {
        if (reservation.isCancelled()) {
            throw protocolConflict(reservation.getOrderId(), "已存在 Cancel 墓碑，拒绝迟到 Try");
        }
        if (!Objects.equals(reservation.getResourceFingerprint(), fingerprint)) {
            throw new AppException(
                    ResponseCode.GROUP_RESERVATION_CONFLICT.getCode(),
                    "同一 orderId 的拼团参数发生变化 orderId=" + reservation.getOrderId(),
                    ResponseCode.GROUP_RESERVATION_CONFLICT.getCategory());
        }
        if (reservation.getTeamId() == null || reservation.getTeamMemberId() == null) {
            throw protocolConflict(reservation.getOrderId(), "Reservation 缺少 team/member 标识");
        }
        return toTryResult(reservation);
    }

    private TryReserveResult toTryResult(GroupOrderReservation reservation) {
        String role = Constants.GroupAction.OPEN_TEAM.equals(reservation.getGroupAction())
                ? Constants.MemberRole.LEADER : Constants.MemberRole.MEMBER;
        return TryReserveResult.builder().orderId(reservation.getOrderId())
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

    private void validateTryRequest(TryReserveCommand request) {
        if (request == null || request.getOrderId() == null || request.getUserId() == null
                || request.getSpuId() == null || request.getActivityId() == null
                || request.getGroupAction() == null) {
            throw new AppException(
                    ResponseCode.INVALID_PARAMETER.getCode(),
                    "orderId/userId/spuId/activityId/groupAction 必填",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        if (Constants.GroupAction.OPEN_TEAM.equals(request.getGroupAction())) {
            if (request.getTargetTeamId() != null || request.getTargetCount() == null
                    || request.getTargetCount() < 2) {
                throw new AppException(
                        ResponseCode.INVALID_PARAMETER.getCode(),
                        "开团参数不合法",
                        ResponseCode.INVALID_PARAMETER.getCategory());
            }
        } else if (Constants.GroupAction.JOIN_TEAM.equals(request.getGroupAction())) {
            if (request.getTargetTeamId() == null) {
                throw new AppException(
                        ResponseCode.INVALID_PARAMETER.getCode(),
                        "参团必须指定 targetTeamId",
                        ResponseCode.INVALID_PARAMETER.getCategory());
            }
        } else {
            throw new AppException(
                    ResponseCode.INVALID_PARAMETER.getCode(),
                    "未知 groupAction",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
    }

    private long effectiveExpireSeconds(Long expireSeconds) {
        return expireSeconds == null || expireSeconds <= 0 ? 900L : expireSeconds;
    }

    private String groupFingerprint(TryReserveCommand request) {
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
        return new AppException(
                ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCode(),
                detail + " orderId=" + orderId,
                ResponseCode.ORDER_CREATION_PROTOCOL_CONFLICT.getCategory());
    }
}
