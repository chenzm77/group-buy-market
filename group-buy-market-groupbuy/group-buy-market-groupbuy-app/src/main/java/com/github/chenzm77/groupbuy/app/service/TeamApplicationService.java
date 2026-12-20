package com.github.chenzm77.groupbuy.app.service;

import com.github.chenzm77.groupbuy.app.integration.outbound.event.TeamClosedEvent;
import com.github.chenzm77.groupbuy.app.integration.outbound.event.TeamSucceededEvent;
import com.github.chenzm77.groupbuy.app.port.ActivityStatsRepository;
import com.github.chenzm77.groupbuy.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import com.github.chenzm77.groupbuy.domain.team.repository.TeamRepository;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.github.chenzm77.groupbuy.types.common.Constants.*;

@Service
@RequiredArgsConstructor
public class TeamApplicationService {
    private final TeamRepository teams;
    private final GroupReservationApplicationService reservations;
    private final ActivityStatsRepository stats;
    private final IntegrationMessagePublisher publisher;
    private final TeamRankingProjection ranking;

    @Transactional
    public void memberPaid(Long orderId, Long paidAt) {
        GroupTeam team = lockTeamForCommittedOrder(orderId);
        TeamMember member = teams.findMemberByOrderIdForUpdate(orderId);
        if (!MemberStatus.WAIT_PAY.equals(member.getStatus())) return;
        // Order 校验个人支付截止时间。付款消息可能晚于实际付款。
        if (!team.isForming() || (paidAt != null && paidAt >= team.getExpireTime() * 1000)) return;

        member.markPaid();
        team.memberPaid();
        teams.updateMember(member);
        teams.update(team);
        ranking.schedule(team);
        if (team.isSuccess()) {
            List<Long> paidOrderIds = teams.findMembersForUpdate(team.getId()).stream()
                    .filter(candidate -> MemberStatus.GROUPING.equals(candidate.getStatus()))
                    .map(TeamMember::getOrderId).toList();
            teams.markPaidMembersSucceeded(team.getId());
            stats.stageTeamSucceeded(team.getId(), team.getActivityId(), team.getSpuId(), team.getTargetCount());
            String key = String.valueOf(team.getId());
            publisher.publish(MqTopic.GROUPBUY_EVENT, MqTag.TEAM_SUCCEEDED,
                    new TeamSucceededEvent(team.getId(), team.getActivityId(), team.getSpuId(),
                            team.getTargetCount(), paidOrderIds, Instant.now().toEpochMilli()),
                    key, MqTag.TEAM_SUCCEEDED + ":" + key, key);
        }
    }

    @Transactional
    public void cancelMember(Long orderId) {
        GroupTeam team = lockTeamForCommittedOrder(orderId);
        TeamMember member = teams.findMemberByOrderIdForUpdate(orderId);
        if (MemberStatus.CANCELED.equals(member.getStatus())) return;
        if (!team.isForming() || !MemberStatus.WAIT_PAY.equals(member.getStatus())) {
            throw new IllegalStateException("不能取消当前团成员 orderId=" + orderId);
        }
        member.cancel();
        team.releaseSeat(false);
        teams.updateMember(member);
        teams.update(team);
        ranking.schedule(team);
    }

    @Transactional
    public void refundMember(Long orderId) {
        GroupTeam team = lockTeamForCommittedOrder(orderId);
        TeamMember member = teams.findMemberByOrderIdForUpdate(orderId);
        String status = member.getStatus();
        if (MemberStatus.REFUNDED.equals(status)) return;
        if (TeamStatus.FAILED_TIMEOUT.equals(team.getStatus()) && MemberStatus.CANCELED.equals(status)) {
            // 关团时只看到待付款，Order 随后确认这笔订单已付款并完成退款。
            member.refund();
            teams.updateMember(member);
            return;
        }
        if (MemberStatus.CANCELED.equals(status)) return;
        if (team.isSuccess() && MemberStatus.GROUP_SUCCESS.equals(status)) {
            team.memberRefundAfterSuccess();
        } else if (team.isForming() && (MemberStatus.GROUPING.equals(status) || MemberStatus.WAIT_PAY.equals(status))) {
            // 退款完成也可能先于支付指令到达。
            team.releaseSeat(MemberStatus.GROUPING.equals(status));
        } else if (!MemberStatus.REFUND_PENDING.equals(status)) {
            throw new IllegalStateException("不能退款当前团成员 orderId=" + orderId);
        }
        member.refund();
        teams.updateMember(member);
        teams.update(team);
        ranking.schedule(team);
    }

    @Transactional
    public boolean closeExpiredTeam(Long teamId, Set<Long> reviewed, boolean withinGrace) {
        GroupTeam team = teams.findByIdForUpdate(teamId);
        if (team == null || !team.isForming() || !team.hasExpired(Instant.now().getEpochSecond())) return true;
        List<TeamMember> members = teams.findMembersForUpdate(teamId);
        if (members.stream().anyMatch(member -> MemberStatus.PENDING_ORDER.equals(member.getStatus())
                || (withinGrace && MemberStatus.WAIT_PAY.equals(member.getStatus()) && !reviewed.contains(member.getOrderId())))) {
            return false;
        }

        var affected = new java.util.ArrayList<Long>();
        for (TeamMember member : members) {
            if (MemberStatus.WAIT_PAY.equals(member.getStatus())) {
                member.cancel();
            } else if (MemberStatus.GROUPING.equals(member.getStatus())) {
                member.awaitRefund();
            } else {
                continue;
            }
            teams.updateMember(member);
            affected.add(member.getOrderId());
        }
        team.timeout();
        teams.update(team);
        stats.stageTeamExpired(team.getId(), team.getActivityId(), team.getSpuId());
        ranking.schedule(team);
        String key = String.valueOf(teamId);
        publisher.publish(MqTopic.GROUPBUY_EVENT, MqTag.TEAM_CLOSED,
                new TeamClosedEvent(teamId, team.getActivityId(), team.getSpuId(),
                        "TIMEOUT", affected, Instant.now().toEpochMilli()),
                key, MqTag.TEAM_CLOSED + ":" + key, key);
        return true;
    }

    private GroupTeam lockTeamForCommittedOrder(Long orderId) {
        // 支付、订单取消和退款都意味着 Order 已经提交。独立的 Confirm 消息可能晚到。
        reservations.confirmOrderCreation(orderId);
        TeamMember member = teams.findMemberByOrderId(orderId);
        if (member == null) throw new IllegalStateException("缺少参团记录 orderId=" + orderId);
        GroupTeam team = teams.findByIdForUpdate(member.getTeamId());
        if (team == null) throw new IllegalStateException("缺少拼团队伍 orderId=" + orderId);
        return team;
    }
}
