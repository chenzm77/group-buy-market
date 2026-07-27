package com.github.chenzm77.groupbuy.domain.service.impl;

import com.github.chenzm77.groupbuy.api.dto.ShopDetailGroupResponseDTO;
import com.github.chenzm77.groupbuy.api.dto.TeamDTO;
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
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class GroupBuyDomainServiceImpl implements GroupBuyDomainService {

    @Resource
    private TeamRepository teamRepository;

    @Resource
    private TeamRankingRepository teamRankingRepository;

    @Override
    public ShopDetailGroupResponseDTO serveForShopDetail(Long activityId) {
        if (activityId == null) return null;

        // 一次 SQL 查出 successTeamCount + successPeopleCount
        Map<String, Object> stats = teamRepository.getActivityGroupStats(activityId);
        int successTeamCount = toInt(stats.get("successTeamCount"));
        int successPeopleCount = toInt(stats.get("successPeopleCount"));

        // 从 Redis ZSet 取 Top N teamId（按还差支付人数升序）
        List<Long> topTeamIds = teamRankingRepository.getTopTeamIds(activityId, 10);
        List<GroupTeam> topTeams = teamRepository.findByIds(topTeamIds);

        return ShopDetailGroupResponseDTO.builder()
                .activityId(activityId)
                .successTeamCount(successTeamCount)
                .successPeopleCount(successPeopleCount)
                .waitingPeopleCount(topTeams.stream().mapToInt(GroupTeam::remainingCount).sum())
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

        // 开团：加入活动 ZSet，score = targetCount - 0 = targetCount（还需 targetCount 人支付）
        teamRankingRepository.addTeam(activityId, team.getId(), targetCount);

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
        }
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
        GroupTeam team = teamRepository.findByIdWithMembers(teamId);
        if (team == null)
            return null;
        if (team.isSuccess())
            return team;

        team.timeout();
        teamRepository.casUpdateStatus(teamId, Constants.TeamStatus.FORMING, Constants.TeamStatus.FAILED_TIMEOUT);
        teamRepository.casUpdateStatus(teamId, Constants.TeamStatus.WAIT_LEADER_ORDER, Constants.TeamStatus.FAILED_TIMEOUT);

        // 团超时：从 ZSet 移除
        teamRankingRepository.removeTeam(team.getActivityId(), teamId);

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
