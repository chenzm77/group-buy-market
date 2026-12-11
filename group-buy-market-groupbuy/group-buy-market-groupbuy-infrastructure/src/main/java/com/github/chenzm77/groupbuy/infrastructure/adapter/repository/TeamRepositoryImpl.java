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
import java.util.List;

@Repository
public class TeamRepositoryImpl implements TeamRepository {

    @Resource
    private TeamMapper teamMapper;
    @Resource
    private TeamMemberMapper memberMapper;
    @Resource
    private SegmentIdGenerator segmentIdGenerator;


    @Override
    public GroupTeam findById(Long teamId) {
        return toEntity(teamMapper.selectById(teamId));
    }

    @Override
    public GroupTeam findByIdForUpdate(Long teamId) {
        return toEntity(teamMapper.selectByIdForUpdate(teamId));
    }

    @Override
    public List<GroupTeam> findByIds(List<Long> ids) {
        return ids.isEmpty() ? List.of() : teamMapper.selectByIds(ids).stream().map(this::toEntity).toList();
    }

    @Override
    public List<GroupTeam> findJoinable(Long activityId, long now, int limit) {
        return teamMapper.selectJoinable(activityId, now, limit).stream().map(this::toEntity).toList();
    }

    @Override
    public List<Long> findExpiredTeamIds(long now, Long afterTeamId, int limit) {
        return teamMapper.selectExpiredTeamIds(now, afterTeamId, limit);
    }

    @Override
    public void save(GroupTeam team) {
        team.setId(segmentIdGenerator.nextId(SegmentBizTag.TEAM));
        teamMapper.insert(toPO(team));
    }

    @Override
    public void update(GroupTeam team) {
        if (teamMapper.update(toPO(team)) != 1) {
            throw new IllegalStateException("拼团队伍更新冲突 teamId=" + team.getId());
        }
        team.setVersion(team.getVersion() + 1);
    }

    @Override
    public TeamMember findMemberByOrderId(Long orderId) {
        return toMemberEntity(memberMapper.selectByOrderId(orderId));
    }

    @Override
    public TeamMember findMemberByOrderIdForUpdate(Long orderId) {
        return toMemberEntity(memberMapper.selectByOrderIdForUpdate(orderId));
    }

    @Override
    public List<TeamMember> findMembersByStatus(Long teamId, String status) {
        return memberMapper.selectByStatus(teamId, status).stream().map(this::toMemberEntity).toList();
    }

    @Override
    public List<TeamMember> findMembersForUpdate(Long teamId) {
        return memberMapper.selectForUpdate(teamId).stream().map(this::toMemberEntity).toList();
    }

    @Override
    public void saveMember(TeamMember member) {
        member.setId(segmentIdGenerator.nextId(SegmentBizTag.TEAM_MEMBER));
        memberMapper.insert(toMemberPO(member));
    }

    @Override
    public void updateMember(TeamMember member) {
        if (memberMapper.update(toMemberPO(member)) != 1) {
            throw new IllegalStateException("拼团成员更新冲突 orderId=" + member.getOrderId());
        }
        member.setVersion(member.getVersion() + 1);
    }

    @Override
    public void markPaidMembersSucceeded(Long teamId) {
        memberMapper.markPaidMembersSucceeded(teamId);
    }

    private GroupTeam toEntity(GroupTeamPO po) {
        if (po == null) return null;
        return GroupTeam.builder()
                .id(po.getId()).activityId(po.getActivityId()).spuId(po.getSpuId())
                .leaderUserId(po.getLeaderUserId()).targetCount(po.getTargetCount())
                .lockedCount(po.getLockedCount()).paidCount(po.getPaidCount())
                .refundCount(po.getRefundCount()).hasRefundAfterSuccess(po.getHasRefundAfterSuccess())
                .status(po.getStatus()).expireTime(po.getExpireTime())
                .createTime(po.getCreateTime()).updateTime(po.getUpdateTime()).version(po.getVersion())
                .build();
    }

    private GroupTeamPO toPO(GroupTeam team) {
        GroupTeamPO po = new GroupTeamPO();
        po.setId(team.getId()); po.setActivityId(team.getActivityId()); po.setSpuId(team.getSpuId());
        po.setLeaderUserId(team.getLeaderUserId()); po.setTargetCount(team.getTargetCount());
        po.setLockedCount(team.getLockedCount()); po.setPaidCount(team.getPaidCount());
        po.setRefundCount(team.getRefundCount()); po.setHasRefundAfterSuccess(team.getHasRefundAfterSuccess());
        po.setStatus(team.getStatus()); po.setExpireTime(team.getExpireTime());
        po.setCreateTime(team.getCreateTime()); po.setUpdateTime(team.getUpdateTime());
        po.setVersion(team.getVersion());
        return po;
    }

    private TeamMember toMemberEntity(TeamMemberPO po) {
        if (po == null) return null;
        return TeamMember.builder()
                .id(po.getId()).teamId(po.getTeamId()).activityId(po.getActivityId())
                .userId(po.getUserId()).orderId(po.getOrderId())
                .role(po.getRole()).status(po.getStatus())
                .createTime(po.getCreateTime()).updateTime(po.getUpdateTime()).version(po.getVersion()).build();
    }

    private TeamMemberPO toMemberPO(TeamMember m) {
        TeamMemberPO po = new TeamMemberPO();
        po.setId(m.getId()); po.setTeamId(m.getTeamId()); po.setActivityId(m.getActivityId());
        po.setUserId(m.getUserId()); po.setOrderId(m.getOrderId());
        po.setRole(m.getRole()); po.setStatus(m.getStatus());
        po.setCreateTime(m.getCreateTime()); po.setUpdateTime(m.getUpdateTime());
        po.setVersion(m.getVersion());
        return po;
    }
}
