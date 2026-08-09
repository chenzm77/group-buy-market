package com.github.chenzm77.groupbuy.domain.team.repository;

import com.github.chenzm77.groupbuy.domain.team.model.aggregate.GroupTeam;
import com.github.chenzm77.groupbuy.domain.team.model.entity.TeamMember;

import java.util.List;
import java.util.Map;

public interface TeamRepository {

    GroupTeam findById(Long teamId);
    GroupTeam findByIdWithMembers(Long teamId);

    /** 按 ID 列表批量查询 */
    List<GroupTeam> findByIds(List<Long> ids);

    void save(GroupTeam team);

    /** CAS：locked_count + 1 WHERE locked_count < target_count */
    int casOccupySeat(Long teamId, Integer targetCount);

    /** 释放一个占位（取消预留时 locked_count - 1） */
    int releaseSeat(Long teamId);

    /** CAS：更新状态 */
    int casUpdateStatus(Long teamId, String fromStatus, String toStatus);

    /** 直接更新团状态（终态操作如超时关团，不需要 CAS） */
    int updateStatus(Long teamId, String status);

    /** CAS：paid_count + 1，满员则状态变 SUCCESS */
    int casMemberPaid(Long teamId, Integer targetCount);

    /** 批量更新成员状态 */
    int batchUpdateMemberStatus(Long teamId, String fromStatus, String toStatus);

    // ===== TeamMember =====
    TeamMember findMemberByRequestId(String requestId);
    TeamMember findMemberById(Long memberId);
    List<TeamMember> findMembersByTeamId(Long teamId);
    List<TeamMember> findMembersByTeamIdAndStatus(Long teamId, String status);

    void saveMember(TeamMember member);
    void updateMemberStatus(Long memberId, String status);
    void updateMemberOrderId(Long memberId, Long orderId);

    /** 查询超时未成团的 team */
    List<GroupTeam> findTimeoutTeams(Long nowSeconds);

    /** 查询 PENDING_ORDER 超时占位成员 ID 列表（幽灵占位短超时扫描） */
    List<Long> findTimeoutPendingOrderMemberIds(Long deadlineSeconds);

    /** 活动成团统计：successTeamCount + successPeopleCount */
    Map<String, Object> getActivityGroupStats(Long activityId);
}
