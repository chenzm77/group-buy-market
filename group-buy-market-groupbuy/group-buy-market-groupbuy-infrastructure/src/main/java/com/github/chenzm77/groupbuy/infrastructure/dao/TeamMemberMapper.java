package com.github.chenzm77.groupbuy.infrastructure.dao;

import com.github.chenzm77.groupbuy.infrastructure.dao.po.TeamMemberPO;
import org.apache.ibatis.annotations.Mapper; import org.apache.ibatis.annotations.Param;
import java.util.List;

@Mapper
public interface TeamMemberMapper {
    TeamMemberPO selectByRequestId(String requestId);
    TeamMemberPO selectById(Long id);
    TeamMemberPO selectByIdForUpdate(Long id);
    TeamMemberPO selectByOrderId(Long orderId);
    TeamMemberPO selectByOrderIdForUpdate(Long orderId);
    List<TeamMemberPO> selectByTeamId(Long teamId);
    List<TeamMemberPO> selectByTeamIdAndStatus(@Param("teamId") Long teamId, @Param("status") String status);
    void insert(TeamMemberPO po);
    void updateStatus(@Param("id") Long id, @Param("status") String status);
    void updateOrderId(@Param("id") Long id, @Param("orderId") Long orderId);
    int casUpdateStatus(@Param("id") Long id, @Param("orderId") Long orderId,
                        @Param("fromStatus") String fromStatus, @Param("toStatus") String toStatus,
                        @Param("expectedVersion") Long expectedVersion);

    /** 查询 PENDING_ORDER 且 create_time 早于截止时间的占位成员（幽灵占位短超时扫描） */
    List<TeamMemberPO> selectTimeoutPendingOrders(@Param("status") String status, @Param("deadline") Long deadline);
}
