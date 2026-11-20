package com.github.chenzm77.groupbuy.app.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.groupbuy.api.v1_0_0.dto.*;
import com.github.chenzm77.groupbuy.app.integration.inbound.command.CancelGroupMemberCommandMessage;
import com.github.chenzm77.groupbuy.app.integration.inbound.command.CloseExpiredTeamCommandMessage;
import com.github.chenzm77.groupbuy.app.integration.inbound.command.MarkGroupMemberPaidCommandMessage;
import com.github.chenzm77.groupbuy.app.integration.inbound.command.RefundGroupMemberCommandMessage;
import com.github.chenzm77.groupbuy.app.integration.inbound.event.OrderCreationAbortedEventMessage;
import com.github.chenzm77.groupbuy.app.integration.inbound.event.OrderCreationCommittedEventMessage;
import com.github.chenzm77.groupbuy.app.integration.outbound.command.CloseExpiredTeamCommand;
import com.github.chenzm77.groupbuy.app.integration.outbound.event.TeamClosedEvent;
import com.github.chenzm77.groupbuy.app.integration.outbound.event.TeamSucceededEvent;
import com.github.chenzm77.groupbuy.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.groupbuy.domain.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.groupbuy.domain.activity.model.ActivityStats;
import com.github.chenzm77.groupbuy.domain.activity.repository.ActivityStatsRepository;
import com.github.chenzm77.groupbuy.domain.ranking.repository.TeamRankingRepository;
import com.github.chenzm77.groupbuy.domain.reservation.model.aggregate.GroupOrderReservation;
import com.github.chenzm77.groupbuy.domain.service.GroupBuyDomainService;
import com.github.chenzm77.groupbuy.domain.service.model.MemberReleaseResult;
import com.github.chenzm77.groupbuy.domain.service.model.TeamCloseResult;
import com.github.chenzm77.groupbuy.domain.service.model.command.ConfirmResult;
import com.github.chenzm77.groupbuy.domain.service.model.command.TryReserveCommand;
import com.github.chenzm77.groupbuy.domain.service.model.command.TryReserveResult;
import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import com.github.chenzm77.groupbuy.types.common.Constants;
import jakarta.annotation.Resource;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Groupbuy 应用服务：用例入口、DTO 转换、事务边界、读模型协作与集成消息发送。
 * 上下文内部的跨聚合编排（Reservation + Team + Member）下沉到 GroupBuyDomainService。
 * 本类不直接操作 GroupOrderReservationRepository 和 TeamRepository，
 * 只调 DomainService 与读模型端口 / 集成消息端口。
 */
@Service
@Slf4j
public class GroupBuyApplicationService {

    @Resource
    private GroupBuyDomainService groupBuyDomainService;
    @Resource
    private IntegrationMessagePublisher integrationMessagePublisher;
    @Resource
    private ActivityStatsRepository activityStatsRepository;
    @Resource
    private TeamRankingRepository teamRankingRepository;
    @Resource
    private OrderCreationDecisionProvider orderCreationDecisionProvider;
    @Resource
    private PlatformTransactionManager transactionManager;

    @Transactional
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
            Map<String, Object> raw = groupBuyDomainService.getActivityGroupStats(activityId);
            successTeamCount = toInt(raw.get("successTeamCount"));
            successMemberCount = toInt(raw.get("successPeopleCount"));
            activeTeamCount = 0;
            joinedMemberCount = 0;
        }
        List<Long> teamIds = teamRankingRepository.getTopTeamIds(activityId, 10);
        List<TeamDTO> teams = groupBuyDomainService.findTeamsByIds(teamIds).stream()
                .map(this::toTeamDTO).collect(Collectors.toList());
        log.debug("event=groupbuy.detail.queried activityId={} teamCount={}", activityId, teams.size());
        return ShopDetailGroupResponseDTO.builder().activityId(activityId).spuId(spuId)
                .successTeamCount(successTeamCount).successMemberCount(successMemberCount)
                .activeTeamCount(activeTeamCount).joinedMemberCount(joinedMemberCount)
                .topWaitingTeams(teams).build();
    }

    @Transactional
    public void memberPaid(MarkGroupMemberPaidCommandMessage request) {
        TeamMember member = resolveMember(request.getOrderId());
        GroupTeam team = groupBuyDomainService.memberPaid(member.getId());
        if (team == null) {
            log.debug("event=groupbuy.member_paid.ignored orderId={}", request.getOrderId());
            return;
        }
        if (team.isSuccess()) {
            teamRankingRepository.removeTeam(team.getActivityId(), team.getId());
            activityStatsRepository.markTeamSuccess(team.getActivityId(), team.getTargetCount());
            List<Long> orderIds = team.getMembers() == null ? java.util.Collections.emptyList()
                    : team.getMembers().stream().filter(m -> m.getOrderId() != null)
                    .map(TeamMember::getOrderId).collect(Collectors.toList());
            String businessKey = String.valueOf(team.getId());
            integrationMessagePublisher.publish(Constants.MqTopic.GROUPBUY_EVENT,
                    Constants.MqTag.TEAM_SUCCEEDED,
                    new TeamSucceededEvent(team.getId(), team.getActivityId(), team.getSpuId(),
                            team.getTargetCount(), orderIds, Instant.now().toEpochMilli()),
                    businessKey, Constants.MqTag.TEAM_SUCCEEDED + ":" + businessKey, businessKey);
            log.info("event=groupbuy.team_succeeded.staged teamId={} activityId={}", team.getId(), team.getActivityId());
        } else {
            teamRankingRepository.decrementScore(team.getActivityId(), team.getId());
        }
        log.info("event=groupbuy.member_paid.staged orderId={} teamId={}", request.getOrderId(), team.getId());
    }

    @Transactional
    public void cancelMember(CancelGroupMemberCommandMessage request) {
        TeamMember member = resolveMember(request.getOrderId());
        groupBuyDomainService.cancelMember(member.getId());
        log.info("event=groupbuy.member_cancel.handled_in_tx orderId={}", request.getOrderId());
    }

    @Transactional
    public void refundMember(RefundGroupMemberCommandMessage request) {
        TeamMember member = resolveMember(request.getOrderId());
        MemberReleaseResult result = groupBuyDomainService.refundMember(request.getRefundId(), member.getId());
        if (result != null && result.isSeatReleasedBeforeSuccess()) {
            teamRankingRepository.incrementScore(result.getTeam().getActivityId(), result.getTeam().getId());
        }
        log.info("event=groupbuy.member_refund.handled_in_tx orderId={} refundId={}", request.getOrderId(), request.getRefundId());
    }

    @Transactional
    public void closeTimeoutTeam(CloseExpiredTeamCommandMessage request) {
        if (request.getExpectedExpireAt() != null
                && Instant.now().toEpochMilli() < request.getExpectedExpireAt()) return;
        closeTimeoutTeamInternal(request.getTeamId());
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
        TryReserveCommand command = TryReserveCommand.builder()
                .orderId(request.getOrderId()).userId(request.getUserId()).spuId(request.getSpuId())
                .activityId(request.getActivityId()).groupAction(request.getGroupAction())
                .targetTeamId(request.getTargetTeamId()).targetCount(request.getTargetCount())
                .expireSeconds(request.getExpireSeconds()).build();
        TryReserveResult result = groupBuyDomainService.tryReserveGroupSeat(command);
        log.info("event=groupbuy.try.handled_in_tx orderId={} teamId={} status={}",
                result.getOrderId(), result.getTeamId(), result.getStatus());
        return TryReserveGroupSeatResponseDTO.builder()
                .orderId(result.getOrderId()).teamId(result.getTeamId())
                .teamMemberId(result.getTeamMemberId()).role(result.getRole())
                .status(result.getStatus()).build();
    }

    @Transactional
    public void confirmOrderCreation(OrderCreationCommittedEventMessage message) {
        Long orderId = message.getOrderId();
        confirmOrderCreationInTransaction(orderId);
    }

    private void confirmOrderCreationInTransaction(Long orderId) {
        ConfirmResult result = groupBuyDomainService.confirmOrderCreation(orderId);
        if (result == null) {
            log.debug("event=groupbuy.creation.confirm.ignored orderId={}", orderId);
            return; // 幂等或后继 no-op
        }
        GroupTeam team = result.getTeam();
        if (Constants.GroupAction.OPEN_TEAM.equals(result.getGroupAction())) {
            long expireAtMillis = result.getExpireAtEpochSecond() * 1000L;
            long nowSec = Instant.now().getEpochSecond();
            long delaySeconds = Math.max(0, result.getExpireAtEpochSecond() - nowSec);
            String businessKey = String.valueOf(team.getId());
            activityStatsRepository.initIfAbsent(team.getActivityId(), team.getSpuId());
            activityStatsRepository.increaseActiveTeam(team.getActivityId());
            activityStatsRepository.increaseJoinedMember(team.getActivityId());
            teamRankingRepository.addTeam(team.getActivityId(), team.getId(), team.getTargetCount());
            integrationMessagePublisher.publishDelay(Constants.MqTopic.GROUPBUY_COMMAND,
                    Constants.MqTag.CLOSE_EXPIRED_TEAM,
                    new CloseExpiredTeamCommand(team.getId(), expireAtMillis),
                    businessKey, Constants.MqTag.CLOSE_EXPIRED_TEAM + ":" + businessKey, businessKey,
                    nowSec + delaySeconds);
        } else {
            activityStatsRepository.increaseJoinedMember(team.getActivityId());
        }
        log.info("event=groupbuy.creation.confirm.staged orderId={} teamId={}", orderId, team.getId());
    }

    @Transactional
    public void cancelOrderCreation(OrderCreationAbortedEventMessage message) {
        Long orderId = message.getOrderId();
        groupBuyDomainService.cancelOrderCreation(orderId);
        log.info("event=groupbuy.creation.cancel.handled_in_tx orderId={}", orderId);
    }

    public GroupReservationDTO queryGroupOrderReservation(Long orderId) {
        GroupOrderReservation reservation = groupBuyDomainService.findReservationByOrderId(orderId);
        log.debug("event=groupbuy.reservation.queried orderId={} found={}", orderId, reservation != null);
        if (reservation == null) return null;
        return GroupReservationDTO.builder().teamId(reservation.getTeamId())
                .teamMemberId(reservation.getTeamMemberId()).status(reservation.getStatus()).build();
    }

    /**
     * 对账用例入口：扫描长期 TRIED，查 Order 创建决策分派 Confirm/Cancel。
     * 查询 Order 创建决策属跨限界上下文编排，留在 Application；具体 Confirm/Cancel 委托 Domain Service。
     * 不按本地年龄盲目释放：Order 不可用/TRYING/未找到时保留。
     */
    public void reconcileTriedReservations(long beforeSeconds, int limit) {
        List<GroupOrderReservation> tried;
        try {
            tried = groupBuyDomainService.findTriedReservations(beforeSeconds, limit);
        } catch (Exception e) {
            log.error("reconcileTriedReservations scan failed", e);
            return;
        }
        for (GroupOrderReservation r : tried) {
            reconcileOne(r);
        }
    }

    private void reconcileOne(GroupOrderReservation r) {
        Long orderId = r.getOrderId();
        OrderCreationDecisionProvider.OrderCreationDecision decision;
        try {
            decision = orderCreationDecisionProvider.query(orderId);
        } catch (Exception e) {
            log.warn("Order decision query failed, keep tried orderId={}", orderId, e);
            return; // RPC 失败：保留，下次再查
        }
        if (!decision.isFound()) {
            log.warn("Order decision not found, keep tried orderId={} (no blind release)", orderId);
            return;
        }
        if (decision.isCommitted()) {
            new TransactionTemplate(transactionManager).executeWithoutResult(
                    status -> confirmOrderCreationInTransaction(orderId));
        } else if (decision.isAborted()) {
            new TransactionTemplate(transactionManager).executeWithoutResult(
                    status -> groupBuyDomainService.cancelOrderCreation(orderId));
        }
        // TRYING：保留
    }

    // ===================== 内部工具 =====================

    private TeamMember resolveMember(Long orderId) {
        TeamMember member = groupBuyDomainService.findMemberByOrderId(orderId);
        if (member == null) {
            throw new AppException(
                    com.github.chenzm77.groupbuy.types.enums.ResponseCode.MEMBER_NOT_FOUND.getCode(),
                    orderId == null ? "orderId 必填" : "orderId 未绑定团成员 orderId=" + orderId,
                    com.github.chenzm77.groupbuy.types.enums.ResponseCode.MEMBER_NOT_FOUND.getCategory());
        }
        return member;
    }

    private TeamCloseResult closeTimeoutTeamInternal(Long teamId) {
        TeamCloseResult result = groupBuyDomainService.closeTimeoutTeam(teamId);
        if (result == null) return null;
        GroupTeam team = result.getTeam();
        teamRankingRepository.removeTeam(team.getActivityId(), team.getId());
        activityStatsRepository.decreaseActiveTeam(team.getActivityId());
        String businessKey = String.valueOf(team.getId());
        integrationMessagePublisher.publish(Constants.MqTopic.GROUPBUY_EVENT,
                Constants.MqTag.TEAM_CLOSED,
                new TeamClosedEvent(team.getId(), team.getActivityId(), team.getSpuId(),
                        "TIMEOUT", result.getCancelOrderIds(), result.getRefundOrderIds(),
                        Instant.now().toEpochMilli()),
                businessKey, Constants.MqTag.TEAM_CLOSED + ":" + businessKey, businessKey);
        log.info("event=groupbuy.team_closed.staged teamId={} activityId={}", team.getId(), team.getActivityId());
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
