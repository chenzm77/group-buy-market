package com.github.chenzm77.groupbuy.infrastructure.dao.mapper;

import com.github.chenzm77.groupbuy.infrastructure.dao.po.TeamMemberPO;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface TeamMemberMapper {
    TeamMemberPO selectByOrderId(Long orderId);
    TeamMemberPO selectByOrderIdForUpdate(Long orderId);
    List<TeamMemberPO> selectByStatus(@Param("teamId") Long teamId, @Param("status") String status);
    List<TeamMemberPO> selectForUpdate(Long teamId);
    void insert(TeamMemberPO row);
    int update(TeamMemberPO row);
    void markPaidMembersSucceeded(Long teamId);
}
