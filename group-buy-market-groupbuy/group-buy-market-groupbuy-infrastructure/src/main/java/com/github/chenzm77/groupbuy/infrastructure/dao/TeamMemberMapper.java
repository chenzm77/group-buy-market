package com.github.chenzm77.groupbuy.infrastructure.dao;

import com.github.chenzm77.groupbuy.infrastructure.dao.po.TeamMemberPO;
import org.apache.ibatis.annotations.Mapper; import org.apache.ibatis.annotations.Param;
import java.util.List;

@Mapper
public interface TeamMemberMapper {
    TeamMemberPO selectByRequestId(String requestId);
    TeamMemberPO selectById(Long id);
    List<TeamMemberPO> selectByTeamId(Long teamId);
    List<TeamMemberPO> selectByTeamIdAndStatus(@Param("teamId") Long teamId, @Param("status") String status);
    void insert(TeamMemberPO po);
    void updateStatus(@Param("id") Long id, @Param("status") String status);
    void updateOrderId(@Param("id") Long id, @Param("orderId") Long orderId);
}
