package com.github.chenzm77.groupbuy.infrastructure.dao;

import com.github.chenzm77.groupbuy.infrastructure.dao.po.GroupTeamPO;
import org.apache.ibatis.annotations.Mapper; import org.apache.ibatis.annotations.Param;
import java.util.List; import java.util.Map;

@Mapper
public interface TeamMapper {
    GroupTeamPO selectById(Long id);
    GroupTeamPO selectByIdForUpdate(Long id);
    void insert(GroupTeamPO po);
    int casOccupySeat(@Param("teamId") Long teamId, @Param("targetCount") Integer targetCount);
    int casOccupySeatForOrder(@Param("teamId") Long teamId, @Param("targetCount") Integer targetCount,
                              @Param("expectedVersion") Long expectedVersion);

    /** 释放一个占位：locked_count - 1 WHERE locked_count > 0 */
    int releaseSeat(@Param("teamId") Long teamId);
    int releaseSeatForOrder(@Param("teamId") Long teamId, @Param("expectedVersion") Long expectedVersion);
    int confirmLeaderTeam(@Param("teamId") Long teamId, @Param("expireTime") Long expireTime,
                          @Param("expectedVersion") Long expectedVersion);
    int cancelLeaderTeam(@Param("teamId") Long teamId, @Param("expectedVersion") Long expectedVersion);
    int casUpdateStatus(@Param("teamId") Long teamId, @Param("fromStatus") String fromStatus, @Param("toStatus") String toStatus);
    /** 直接更新团状态（终态操作如超时关团，不需要 CAS） */
    int updateStatus(@Param("teamId") Long teamId, @Param("status") String status);
    int casMemberPaid(@Param("teamId") Long teamId, @Param("targetCount") Integer targetCount);
    int releasePaidSeat(@Param("teamId") Long teamId);
    int recordRefundAfterSuccess(@Param("teamId") Long teamId);

    /** 查询活动成团统计：successTeamCount + successPeopleCount（SUCCESS 团的 paid_count 之和） */
    Map<String, Object> selectActivityGroupStats(@Param("activityId") Long activityId);

    /** 按 teamId 列表批量查询团信息 */
    List<GroupTeamPO> selectByIds(@Param("ids") List<Long> ids);

    List<GroupTeamPO> selectTimeoutTeams(@Param("nowSeconds") Long nowSeconds);
    int batchUpdateMemberStatus(@Param("teamId") Long teamId, @Param("fromStatus") String fromStatus, @Param("toStatus") String toStatus);
    // ===== GroupOrderReservation (TCC) =====
    com.github.chenzm77.groupbuy.infrastructure.dao.po.GroupOrderReservationPO selectGroupOrderReservationByOrderId(Long orderId);
    com.github.chenzm77.groupbuy.infrastructure.dao.po.GroupOrderReservationPO selectGroupOrderReservationByOrderIdForUpdate(Long orderId);
    void insertGroupOrderReservation(com.github.chenzm77.groupbuy.infrastructure.dao.po.GroupOrderReservationPO po);
    int bindGroupOrderReservationResources(@Param("id") Long id, @Param("teamId") Long teamId,
        @Param("teamMemberId") Long teamMemberId, @Param("expectedVersion") Long expectedVersion);
    int updateGroupOrderReservationStatusCas(@org.apache.ibatis.annotations.Param("id") Long id,
        @org.apache.ibatis.annotations.Param("expectedStatus") String expectedStatus,
        @org.apache.ibatis.annotations.Param("targetStatus") String targetStatus,
        @org.apache.ibatis.annotations.Param("expectedVersion") Long expectedVersion);
    java.util.List<com.github.chenzm77.groupbuy.infrastructure.dao.po.GroupOrderReservationPO> selectGroupOrderReservationTriedBefore(
        @org.apache.ibatis.annotations.Param("beforeSeconds") long beforeSeconds, @org.apache.ibatis.annotations.Param("limit") int limit);
}
