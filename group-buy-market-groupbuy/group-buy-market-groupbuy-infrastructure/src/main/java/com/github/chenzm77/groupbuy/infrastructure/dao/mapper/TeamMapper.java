package com.github.chenzm77.groupbuy.infrastructure.dao.mapper;

import com.github.chenzm77.groupbuy.infrastructure.dao.po.GroupOrderReservationPO;
import com.github.chenzm77.groupbuy.infrastructure.dao.po.GroupTeamPO;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface TeamMapper {
    GroupTeamPO selectById(Long id);
    GroupTeamPO selectByIdForUpdate(Long id);
    List<GroupTeamPO> selectByIds(@Param("ids") List<Long> ids);
    List<GroupTeamPO> selectJoinable(@Param("activityId") Long activityId, @Param("now") long now, @Param("limit") int limit);
    List<Long> selectExpiredTeamIds(@Param("now") long now, @Param("afterTeamId") Long afterTeamId, @Param("limit") int limit);
    void insert(GroupTeamPO row);
    int update(GroupTeamPO row);

    // ===== GroupOrderReservation (TCC) =====
    GroupOrderReservationPO selectGroupOrderReservationByOrderId(Long orderId);
    GroupOrderReservationPO selectGroupOrderReservationByOrderIdForUpdate(Long orderId);
    void insertOrLockGroupOrderReservation(GroupOrderReservationPO po);
    int bindGroupOrderReservationResources(@Param("id") Long id, @Param("teamId") Long teamId,
        @Param("teamMemberId") Long teamMemberId, @Param("expectedVersion") Long expectedVersion);
    int updateGroupOrderReservationStatusCas(@Param("id") Long id,
        @Param("expectedStatus") String expectedStatus,
        @Param("targetStatus") String targetStatus,
        @Param("expectedVersion") Long expectedVersion);
    List<GroupOrderReservationPO> selectGroupOrderReservationTriedBefore(
        @Param("beforeSeconds") long beforeSeconds, @Param("afterCreatedAt") Long afterCreatedAt, @Param("afterOrderId") Long afterOrderId, @Param("limit") int limit);
}
