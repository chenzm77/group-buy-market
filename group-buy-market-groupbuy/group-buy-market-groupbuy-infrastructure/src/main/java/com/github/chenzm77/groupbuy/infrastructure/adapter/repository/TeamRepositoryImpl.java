package com.github.chenzm77.groupbuy.infrastructure.adapter.repository;

import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import com.github.chenzm77.groupbuy.domain.team.repository.TeamRepository;
import com.github.chenzm77.groupbuy.infrastructure.dao.mapper.TeamMapper;
import com.github.chenzm77.groupbuy.infrastructure.dao.mapper.TeamMemberMapper;
import com.github.chenzm77.groupbuy.infrastructure.dao.po.GroupTeamPO;
import com.github.chenzm77.groupbuy.infrastructure.dao.po.TeamMemberPO;
import org.springframework.stereotype.Repository;
import com.github.chenzm77.groupbuy.infrastructure.util.segment.SegmentBizTag;
import com.github.chenzm77.groupbuy.infrastructure.util.segment.SegmentIdGenerator;

import jakarta.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Repository
public class TeamRepositoryImpl implements TeamRepository {

    @Resource
    private TeamMapper teamMapper;
    @Resource
    private TeamMemberMapper memberMapper;
    @Resource private SegmentIdGenerator segmentIdGenerator;

    @Override
    public GroupTeam findById(Long teamId) {
        GroupTeamPO po = teamMapper.selectById(teamId);
        return po == null ? null : toEntity(po, null);
    }

    @Override
    public GroupTeam findByIdForUpdate(Long teamId) {
        GroupTeamPO po = teamMapper.selectByIdForUpdate(teamId);
        return po == null ? null : toEntity(po, null);
    }

    @Override
    public GroupTeam findByIdWithMembers(Long teamId) {
        GroupTeamPO po = teamMapper.selectById(teamId);
        if (po == null) return null;
        List<TeamMemberPO> memberPOs = memberMapper.selectByTeamId(teamId);
        return toEntity(po, memberPOs);
    }

    @Override
    public List<GroupTeam> findByIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) return Collections.emptyList();
        List<GroupTeamPO> pos = teamMapper.selectByIds(ids);
        return pos.stream().map(po -> toEntity(po, null)).collect(Collectors.toList());
    }

    @Override
    public void save(GroupTeam team) {
        if (team.getId() == null) team.setId(segmentIdGenerator.nextId(SegmentBizTag.TEAM));
        GroupTeamPO po = toPO(team);
        teamMapper.insert(po);
        team.setId(po.getId());
    }

    @Override
    public int casOccupySeat(Long teamId, Integer targetCount) { return teamMapper.casOccupySeat(teamId, targetCount); }
    @Override
    public int casOccupySeatForOrder(Long teamId, Integer targetCount, Long expectedVersion) {
        return teamMapper.casOccupySeatForOrder(teamId, targetCount, expectedVersion);
    }
    @Override
    public int releaseSeat(Long teamId) { return teamMapper.releaseSeat(teamId); }
    @Override
    public int releaseSeatForOrder(Long teamId, Long expectedVersion) {
        return teamMapper.releaseSeatForOrder(teamId, expectedVersion);
    }
    @Override
    public int confirmLeaderTeam(Long teamId, Long expireTime, Long expectedVersion) {
        return teamMapper.confirmLeaderTeam(teamId, expireTime, expectedVersion);
    }
    @Override
    public int cancelLeaderTeam(Long teamId, Long expectedVersion) {
        return teamMapper.cancelLeaderTeam(teamId, expectedVersion);
    }
    @Override
    public int casUpdateStatus(Long teamId, String fromStatus, String toStatus) { return teamMapper.casUpdateStatus(teamId, fromStatus, toStatus); }
    @Override
    public int updateStatus(Long teamId, String status) { return teamMapper.updateStatus(teamId, status); }
    @Override
    public int casMemberPaid(Long teamId, Integer targetCount) { return teamMapper.casMemberPaid(teamId, targetCount); }
    @Override
    public int releasePaidSeat(Long teamId) { return teamMapper.releasePaidSeat(teamId); }
    @Override
    public int recordRefundAfterSuccess(Long teamId) { return teamMapper.recordRefundAfterSuccess(teamId); }
    @Override
    public int batchUpdateMemberStatus(Long teamId, String fromStatus, String toStatus) { return teamMapper.batchUpdateMemberStatus(teamId, fromStatus, toStatus); }

    @Override
    public TeamMember findMemberByRequestId(String requestId) {
        TeamMemberPO po = memberMapper.selectByRequestId(requestId);
        return po == null ? null : toMemberEntity(po);
    }
    @Override
    public TeamMember findMemberById(Long memberId) {
        TeamMemberPO po = memberMapper.selectById(memberId);
        return po == null ? null : toMemberEntity(po);
    }
    @Override
    public TeamMember findMemberByIdForUpdate(Long memberId) {
        TeamMemberPO po = memberMapper.selectByIdForUpdate(memberId);
        return po == null ? null : toMemberEntity(po);
    }
    @Override
    public TeamMember findMemberByOrderId(Long orderId) {
        TeamMemberPO po = memberMapper.selectByOrderId(orderId);
        return po == null ? null : toMemberEntity(po);
    }
    @Override
    public TeamMember findMemberByOrderIdForUpdate(Long orderId) {
        TeamMemberPO po = memberMapper.selectByOrderIdForUpdate(orderId);
        return po == null ? null : toMemberEntity(po);
    }
    @Override
    public List<TeamMember> findMembersByTeamId(Long teamId) {
        return memberMapper.selectByTeamId(teamId).stream().map(this::toMemberEntity).collect(Collectors.toList());
    }
    @Override
    public List<TeamMember> findMembersByTeamIdAndStatus(Long teamId, String status) {
        return memberMapper.selectByTeamIdAndStatus(teamId, status).stream().map(this::toMemberEntity).collect(Collectors.toList());
    }
    @Override
    public void saveMember(TeamMember member) {
        if (member.getId() == null) member.setId(segmentIdGenerator.nextId(SegmentBizTag.TEAM_MEMBER));
        TeamMemberPO po = toMemberPO(member);
        memberMapper.insert(po);
        member.setId(po.getId());
    }
    @Override
    public void updateMemberStatus(Long memberId, String status) { memberMapper.updateStatus(memberId, status); }
    @Override
    public void updateMemberOrderId(Long memberId, Long orderId) { memberMapper.updateOrderId(memberId, orderId); }
    @Override
    public int casUpdateMemberStatus(Long memberId, Long orderId, String fromStatus,
                                     String toStatus, Long expectedVersion) {
        return memberMapper.casUpdateStatus(memberId, orderId, fromStatus, toStatus, expectedVersion);
    }

    @Override
    public List<Long> findTimeoutPendingOrderMemberIds(Long deadlineSeconds) {
        List<TeamMemberPO> pos = memberMapper.selectTimeoutPendingOrders(
                com.github.chenzm77.groupbuy.types.common.Constants.MemberStatus.PENDING_ORDER, deadlineSeconds);
        return pos.stream().map(TeamMemberPO::getId).collect(Collectors.toList());
    }

    @Override
    public List<GroupTeam> findTimeoutTeams(Long nowSeconds) {
        return teamMapper.selectTimeoutTeams(nowSeconds).stream().map(po -> toEntity(po, null)).collect(Collectors.toList());
    }

    @Override
    public Map<String, Object> getActivityGroupStats(Long activityId) {
        return teamMapper.selectActivityGroupStats(activityId);
    }

    private GroupTeam toEntity(GroupTeamPO po, List<TeamMemberPO> memberPOs) {
        return GroupTeam.builder()
                .id(po.getId()).activityId(po.getActivityId()).spuId(po.getSpuId()).skuId(po.getSkuId())
                .leaderUserId(po.getLeaderUserId()).targetCount(po.getTargetCount())
                .lockedCount(po.getLockedCount()).paidCount(po.getPaidCount())
                .refundCount(po.getRefundCount()).hasRefundAfterSuccess(po.getHasRefundAfterSuccess())
                .status(po.getStatus()).expireTime(po.getExpireTime())
                .createTime(po.getCreateTime()).updateTime(po.getUpdateTime()).version(po.getVersion())
                .members(memberPOs == null ? null : memberPOs.stream().map(this::toMemberEntity).collect(Collectors.toList()))
                .build();
    }

    private GroupTeamPO toPO(GroupTeam team) {
        GroupTeamPO po = new GroupTeamPO();
        po.setId(team.getId()); po.setActivityId(team.getActivityId()); po.setSpuId(team.getSpuId()); po.setSkuId(team.getSkuId());
        po.setLeaderUserId(team.getLeaderUserId()); po.setTargetCount(team.getTargetCount());
        po.setLockedCount(team.getLockedCount()); po.setPaidCount(team.getPaidCount());
        po.setRefundCount(team.getRefundCount()); po.setHasRefundAfterSuccess(team.getHasRefundAfterSuccess());
        po.setStatus(team.getStatus()); po.setExpireTime(team.getExpireTime());
        po.setCreateTime(team.getCreateTime()); po.setUpdateTime(team.getUpdateTime());
        po.setVersion(team.getVersion());
        return po;
    }

    private TeamMember toMemberEntity(TeamMemberPO po) {
        return TeamMember.builder()
                .id(po.getId()).teamId(po.getTeamId()).activityId(po.getActivityId())
                .userId(po.getUserId()).orderId(po.getOrderId()).requestId(po.getRequestId())
                .role(po.getRole()).status(po.getStatus())
                .createTime(po.getCreateTime()).updateTime(po.getUpdateTime()).version(po.getVersion()).build();
    }

    private TeamMemberPO toMemberPO(TeamMember m) {
        TeamMemberPO po = new TeamMemberPO();
        po.setId(m.getId()); po.setTeamId(m.getTeamId()); po.setActivityId(m.getActivityId());
        po.setUserId(m.getUserId()); po.setOrderId(m.getOrderId()); po.setRequestId(m.getRequestId());
        po.setRole(m.getRole()); po.setStatus(m.getStatus());
        po.setCreateTime(m.getCreateTime()); po.setUpdateTime(m.getUpdateTime());
        po.setVersion(m.getVersion());
        return po;
    }
}
