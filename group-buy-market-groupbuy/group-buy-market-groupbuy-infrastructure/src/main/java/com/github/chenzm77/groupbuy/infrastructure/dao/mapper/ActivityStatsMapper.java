package com.github.chenzm77.groupbuy.infrastructure.dao.mapper;

import com.github.chenzm77.groupbuy.infrastructure.dao.po.ActivityStatsPO;
import org.apache.ibatis.annotations.Param;

public interface ActivityStatsMapper {

    int recordConfirmedMember(@Param("activityId") Long activityId, @Param("spuId") Long spuId, @Param("opened") int opened);
    ActivityStatsPO selectByActivityId(@Param("activityId") Long activityId);

    int markTeamSuccess(@Param("activityId") Long activityId, @Param("teamSize") Integer teamSize);

    int decreaseActiveTeam(@Param("activityId") Long activityId);
}
