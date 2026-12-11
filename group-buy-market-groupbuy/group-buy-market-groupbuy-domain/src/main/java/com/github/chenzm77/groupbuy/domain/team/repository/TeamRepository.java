package com.github.chenzm77.groupbuy.domain.team.repository;

import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;
import java.util.List;

public interface TeamRepository {
    GroupTeam findById(Long teamId);
    GroupTeam findByIdForUpdate(Long teamId);
    List<GroupTeam> findByIds(List<Long> ids);
    List<GroupTeam> findJoinable(Long activityId, long now, int limit);
    List<Long> findExpiredTeamIds(long now, Long afterTeamId, int limit);
    void save(GroupTeam team);
    void update(GroupTeam team);

    // 成员写入前先锁所属团。orderId 和 teamId 在成员生成后不可变。
    TeamMember findMemberByOrderId(Long orderId);
    TeamMember findMemberByOrderIdForUpdate(Long orderId);
    List<TeamMember> findMembersByStatus(Long teamId, String status);
    List<TeamMember> findMembersForUpdate(Long teamId);
    void saveMember(TeamMember member);
    void updateMember(TeamMember member);
    void markPaidMembersSucceeded(Long teamId);
}
