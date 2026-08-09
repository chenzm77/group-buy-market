package com.github.chenzm77.groupbuy.infrastructure.dao;

import com.github.chenzm77.groupbuy.infrastructure.dao.po.GroupTeamPO;
import org.apache.ibatis.annotations.Mapper; import org.apache.ibatis.annotations.Param;
import java.util.List; import java.util.Map;

@Mapper
public interface TeamMapper {
    GroupTeamPO selectById(Long id);
    void insert(GroupTeamPO po);
    int casOccupySeat(@Param("teamId") Long teamId, @Param("targetCount") Integer targetCount);

    /** 释放一个占位：locked_count - 1 WHERE locked_count > 0 */
    int releaseSeat(@Param("teamId") Long teamId);
    int casUpdateStatus(@Param("teamId") Long teamId, @Param("fromStatus") String fromStatus, @Param("toStatus") String toStatus);
    /** 直接更新团状态（终态操作如超时关团，不需要 CAS） */
    int updateStatus(@Param("teamId") Long teamId, @Param("status") String status);
    int casMemberPaid(@Param("teamId") Long teamId, @Param("targetCount") Integer targetCount);

    /** 查询活动成团统计：successTeamCount + successPeopleCount（SUCCESS 团的 paid_count 之和） */
    Map<String, Object> selectActivityGroupStats(@Param("activityId") Long activityId);

    /** 按 teamId 列表批量查询团信息 */
    List<GroupTeamPO> selectByIds(@Param("ids") List<Long> ids);

    List<GroupTeamPO> selectTimeoutTeams(@Param("nowSeconds") Long nowSeconds);
    int batchUpdateMemberStatus(@Param("teamId") Long teamId, @Param("fromStatus") String fromStatus, @Param("toStatus") String toStatus);
}
