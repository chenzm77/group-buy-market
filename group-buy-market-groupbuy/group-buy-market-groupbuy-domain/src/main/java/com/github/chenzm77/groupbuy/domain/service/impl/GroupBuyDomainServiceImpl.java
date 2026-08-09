package com.github.chenzm77.groupbuy.domain.service.impl;

import com.github.chenzm77.groupbuy.api.dto.CloseTimeoutTeamCommandDTO;
import com.github.chenzm77.groupbuy.api.dto.ShopDetailGroupResponseDTO;
import com.github.chenzm77.groupbuy.api.dto.TeamDTO;
import com.github.chenzm77.groupbuy.domain.activity.model.ActivityStats;
import com.github.chenzm77.groupbuy.domain.activity.repository.ActivityStatsRepository;
import com.github.chenzm77.groupbuy.domain.event.*;
import com.github.chenzm77.groupbuy.domain.ranking.repository.TeamRankingRepository;
import com.github.chenzm77.groupbuy.domain.service.GroupBuyDomainService;
import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import com.github.chenzm77.groupbuy.domain.team.repository.TeamRepository;
import com.github.chenzm77.groupbuy.types.common.Constants;
import com.github.chenzm77.groupbuy.types.enums.ResponseCode;
import com.github.chenzm77.groupbuy.types.exception.AppException;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class GroupBuyDomainServiceImpl implements GroupBuyDomainService {

    @Resource
    private TeamRepository teamRepository;

    @Resource
    private TeamRankingRepository teamRankingRepository;

    @Resource
    private ActivityStatsRepository activityStatsRepository;

    @Resource
    private DomainEventPublisher domainEventPublisher;

    @Override
    public ShopDetailGroupResponseDTO serveForShopDetail(Long activityId) {
        if (activityId == null) return null;

        // v2.0：优先从 group_buy_activity_stats 读模型获取统计
        ActivityStats stats = activityStatsRepository.queryByActivityId(activityId);
        int successTeamCount;
        int successMemberCount;
        int activeTeamCount;
        int joinedMemberCount;
        Long spuId = null;

        if (stats != null) {
            successTeamCount = stats.getSuccessTeamCount() != null ? stats.getSuccessTeamCount() : 0;
            successMemberCount = stats.getSuccessMemberCount() != null ? stats.getSuccessMemberCount() : 0;
            activeTeamCount = stats.getActiveTeamCount() != null ? stats.getActiveTeamCount() : 0;
            joinedMemberCount = stats.getJoinedMemberCount() != null ? stats.getJoinedMemberCount() : 0;
            spuId = stats.getSpuId();
        } else {
            // 降级：实时统计（stats 表未初始化时）
            Map<String, Object> rawStats = teamRepository.getActivityGroupStats(activityId);
            successTeamCount = toInt(rawStats.get("successTeamCount"));
            successMemberCount = toInt(rawStats.get("successPeopleCount"));
            activeTeamCount = 0;
            joinedMemberCount = 0;
        }

        // 从 Redis ZSet 取 Top N 可参团 teamId（按还差支付人数升序）
        List<Long> topTeamIds = teamRankingRepository.getTopTeamIds(activityId, 10);
        List<GroupTeam> topTeams = teamRepository.findByIds(topTeamIds);

        return ShopDetailGroupResponseDTO.builder()
                .activityId(activityId)
                .spuId(spuId)
                .successTeamCount(successTeamCount)
                .activeTeamCount(activeTeamCount)
                .successMemberCount(successMemberCount)
                .joinedMemberCount(joinedMemberCount)
                .topWaitingTeams(topTeams.stream().map(this::toTeamDTO).collect(Collectors.toList()))
                .build();
    }

    @Override
    public TeamMember occupyTeamSeat(String requestId, Long userId, Long activityId, Long skuId,
                                     String groupAction, Long teamId, Integer targetCount, Long expireSeconds) {
        TeamMember existing = teamRepository.findMemberByRequestId(requestId);
        if (existing != null)
            return existing;

        if ("OPEN_TEAM".equals(groupAction)) {
            return openTeam(requestId, userId, activityId, skuId, targetCount, expireSeconds);
        } else {
            return joinTeam(requestId, userId, activityId, skuId, teamId);
        }
    }

    private TeamMember openTeam(String requestId, Long userId, Long activityId, Long skuId,
                                Integer targetCount, Long expireSeconds) {
        GroupTeam team = GroupTeam.builder()
                .activityId(activityId).skuId(skuId).leaderUserId(userId)
                .targetCount(targetCount).build();
        team.open(expireSeconds);
        teamRepository.save(team);

        TeamMember member = TeamMember.builder()
                .teamId(team.getId()).activityId(activityId).userId(userId).requestId(requestId).build();
        member.init(Constants.MemberRole.LEADER);
        teamRepository.saveMember(member);

        // 开团：加入活动 ZSet，score = targetCount（还需 targetCount 人支付）
        teamRankingRepository.addTeam(activityId, team.getId(), targetCount);

        // v2.0：发布 TeamCreatedEvent，驱动 stats/zset 投影
        domainEventPublisher.publish(new TeamCreatedEvent(
                team.getId(), activityId, skuId, userId, targetCount));

        return member;
    }

    private TeamMember joinTeam(String requestId, Long userId, Long activityId, Long skuId, Long teamId) {
        GroupTeam team = teamRepository.findById(teamId);
        if (team == null)
            throw new AppException(ResponseCode.TEAM_NOT_FOUND.getCode(), ResponseCode.TEAM_NOT_FOUND.getInfo());
        if (!team.isJoinable())
            throw new AppException(ResponseCode.TEAM_NOT_JOINABLE.getCode(), ResponseCode.TEAM_NOT_JOINABLE.getInfo());

        int updated = teamRepository.casOccupySeat(teamId, team.getTargetCount());
        if (updated != 1)
            throw new AppException(ResponseCode.TEAM_FULL.getCode(), ResponseCode.TEAM_FULL.getInfo());

        TeamMember member = TeamMember.builder()
                .teamId(teamId).activityId(activityId).userId(userId).requestId(requestId).build();
        member.init(Constants.MemberRole.MEMBER);
        teamRepository.saveMember(member);

        // v2.0：发布 TeamJoinedEvent，驱动 stats/zset 投影
        GroupTeam refreshed = teamRepository.findById(teamId);
        int remainingSlots = refreshed != null ? refreshed.remainingCount() : 0;
        domainEventPublisher.publish(new TeamJoinedEvent(
                teamId, activityId, skuId, remainingSlots));

        return member;
    }

    @Override
    public void bindOrder(Long teamMemberId, Long orderId) {
        TeamMember member = teamRepository.findMemberById(teamMemberId);
        if (member == null) throw new AppException(ResponseCode.MEMBER_NOT_FOUND.getCode(), ResponseCode.MEMBER_NOT_FOUND.getInfo());
        member.bindOrder(orderId);
        teamRepository.updateMemberOrderId(teamMemberId, orderId);
        teamRepository.updateMemberStatus(teamMemberId, member.getStatus());

        GroupTeam team = teamRepository.findById(member.getTeamId());
        if (team != null && Constants.TeamStatus.WAIT_LEADER_ORDER.equals(team.getStatus())) {
            teamRepository.casUpdateStatus(team.getId(), Constants.TeamStatus.WAIT_LEADER_ORDER, Constants.TeamStatus.FORMING);
            // v2.1：团进入 FORMING 后发送 CloseExpiredTeam 延时命令，DB 扫描兜底
            long expireAtSec = team.getExpireTime() != null ? team.getExpireTime() : 0L;
            long remainSec = Math.max(0, expireAtSec - Instant.now().getEpochSecond());
            domainEventPublisher.sendDelayCommand(Constants.MqTopic.GROUPBUY_COMMAND,
                    Constants.MqTag.CLOSE_EXPIRED_TEAM,
                    CloseTimeoutTeamCommandDTO.builder()
                            .teamId(team.getId())
                            .expectedExpireAt(expireAtSec * 1000L)
                            .build(),
                    (int) remainSec);
        }
    }

    @Override
    public List<Long> findExpiredTeamIds(long nowSeconds) {
        return teamRepository.findTimeoutTeams(nowSeconds).stream()
                .map(GroupTeam::getId)
                .collect(Collectors.toList());
    }

    @Override
    public void bindGroupOrder(String requestId, Long orderId) {
        TeamMember member = teamRepository.findMemberByRequestId(requestId);
        if (member == null) {
            throw new AppException(ResponseCode.MEMBER_NOT_FOUND.getCode(), ResponseCode.MEMBER_NOT_FOUND.getInfo());
        }
        bindOrder(member.getId(), orderId);
    }

    @Override
    public void cancelGroupReservation(String requestId, String reason) {
        TeamMember member = teamRepository.findMemberByRequestId(requestId);
        if (member == null) {
            return;
        }
        String status = member.getStatus();
        // 只允许未支付成员状态取消；已支付/已成团需走退款
        if (!Constants.MemberStatus.PENDING_ORDER.equals(status)
                && !Constants.MemberStatus.WAIT_PAY.equals(status)) {
            return;
        }
        member.cancel();
        teamRepository.updateMemberStatus(member.getId(), member.getStatus());

        // 团 locked_count - 1（原子）
        teamRepository.releaseSeat(member.getTeamId());

        GroupTeam team = teamRepository.findById(member.getTeamId());
        if (team != null) {
            // ZSet：团还需更多人支付 → score +1
            teamRankingRepository.incrementScore(team.getActivityId(), team.getId());
            // v2.1：成员释放（预留取消/补偿）→ TeamMemberReleased 事件；PENDING_ORDER 释放公开投影不得"反向加回"
            domainEventPublisher.publish(new TeamMemberReleasedEvent(
                    team.getId(), member.getId(), team.getActivityId(), team.getSkuId(),
                    member.getUserId(), status, team.remainingCount(), reason));
            // 团长取消且团尚未进入 FORMING → 关闭 WAIT_LEADER_ORDER 团
            if (Constants.MemberRole.LEADER.equals(member.getRole())
                    && Constants.TeamStatus.WAIT_LEADER_ORDER.equals(team.getStatus())) {
                team.cancel();
                teamRepository.updateStatus(team.getId(), Constants.TeamStatus.CANCELED);
                teamRankingRepository.removeTeam(team.getActivityId(), team.getId());
            }
        }
    }

    @Override
    public TeamMember queryGroupReservation(String requestId) {
        return teamRepository.findMemberByRequestId(requestId);
    }

    @Override
    public TeamMember findMemberById(Long memberId) {
        return teamRepository.findMemberById(memberId);
    }

    @Override
    public List<Long> findExpiredPendingOrderMemberIds(long deadlineSeconds) {
        return teamRepository.findTimeoutPendingOrderMemberIds(deadlineSeconds);
    }

    @Override
    public GroupTeam memberPaid(Long teamMemberId) {
        TeamMember member = teamRepository.findMemberById(teamMemberId);
        if (member == null) throw new AppException(ResponseCode.MEMBER_NOT_FOUND.getCode(), ResponseCode.MEMBER_NOT_FOUND.getInfo());
        member.markPaid();
        teamRepository.updateMemberStatus(teamMemberId, member.getStatus());

        GroupTeam team = teamRepository.findByIdWithMembers(member.getTeamId());
        if (team == null) throw new AppException(ResponseCode.TEAM_NOT_FOUND.getCode(), ResponseCode.TEAM_NOT_FOUND.getInfo());

        teamRepository.casMemberPaid(team.getId(), team.getTargetCount());
        team = teamRepository.findByIdWithMembers(member.getTeamId()); // 刷新

        if (team.isSuccess()) {
            // 成团：从 ZSet 移除
            teamRankingRepository.removeTeam(team.getActivityId(), team.getId());
            teamRepository.batchUpdateMemberStatus(team.getId(), Constants.MemberStatus.GROUPING, Constants.MemberStatus.GROUP_SUCCESS);
            // v2.1：TeamSucceeded 携带 orderIds（来自已绑定成员，order 据此推进各订单进入 WAIT_SHIP）
            List<Long> orderIds = team.getMembers() == null ? java.util.Collections.emptyList()
                    : team.getMembers().stream()
                        .filter(m -> m.getOrderId() != null)
                        .map(TeamMember::getOrderId)
                        .collect(Collectors.toList());
            domainEventPublisher.publish(new TeamSucceededEvent(
                    team.getId(), team.getActivityId(), team.getSkuId(), team.getTargetCount(), orderIds));
        } else {
            // 支付成功但未成团：ZSet score -1
            teamRankingRepository.decrementScore(team.getActivityId(), team.getId());
        }
        return team;
    }

    @Override
    public void cancelMember(Long teamMemberId) {
        TeamMember member = teamRepository.findMemberById(teamMemberId);
        if (member == null) return;
        member.cancel();
        teamRepository.updateMemberStatus(teamMemberId, member.getStatus());
    }

    @Override
    public void refundMember(String refundId, Long teamMemberId) {
        TeamMember member = teamRepository.findMemberById(teamMemberId);
        if (member == null) return;
        member.refund();
        teamRepository.updateMemberStatus(teamMemberId, member.getStatus());

        GroupTeam team = teamRepository.findById(member.getTeamId());
        if (team == null) return;

        if (team.isSuccess()) {
            // 成团后退款：不影响 ZSet（已移除），只记录成团后退款标识
            team.memberRefundAfterSuccess();
        } else {
            // 成团前退款：ZSet score +1
            teamRankingRepository.incrementScore(team.getActivityId(), team.getId());
        }
    }

    @Override
    public GroupTeam closeTimeoutTeam(Long teamId) {
        // 1. 加载团及成员
        GroupTeam team = teamRepository.findByIdWithMembers(teamId);
        if (team == null) {
            return null;
        }
        if (team.isSuccess()) {
            return team; // 已成团，不超时
        }

        List<TeamMember> members = team.getMembers();
        List<Long> cancelOrderIds = new ArrayList<>();
        List<Long> refundOrderIds = new ArrayList<>();

        // 2. 按成员状态分类处理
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

        // 3. 团状态 → FAILED_TIMEOUT（终态操作，不需要 CAS）
        teamRepository.updateStatus(teamId, Constants.TeamStatus.FAILED_TIMEOUT);

        // 4. 从活动 ZSet 移除
        teamRankingRepository.removeTeam(team.getActivityId(), teamId);

        // 5. 发布事件，通知订单服务处理取消/退款 + stats/zset 投影
        domainEventPublisher.publish(new TeamClosedEvent(
                teamId, team.getActivityId(), team.getSkuId(), "TIMEOUT",
                cancelOrderIds, refundOrderIds));

        // 6. 返回最新状态
        return teamRepository.findByIdWithMembers(teamId);
    }

    private TeamDTO toTeamDTO(GroupTeam team) {
        return TeamDTO.builder()
                .teamId(team.getId()).activityId(team.getActivityId()).skuId(team.getSkuId())
                .leaderUserId(team.getLeaderUserId()).targetCount(team.getTargetCount())
                .lockedCount(team.getLockedCount()).paidCount(team.getPaidCount())
                .remainingCount(team.remainingCount()).status(team.getStatus())
                .expireTime(team.getExpireTime()).build();
    }

    private int toInt(Object obj) {
        if (obj == null)
            return 0;
        if (obj instanceof Number)
            return ((Number) obj).intValue();
        return Integer.parseInt(obj.toString());
    }
}
