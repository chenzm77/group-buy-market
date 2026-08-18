package com.github.chenzm77.groupbuy.infrastructure.dao;

import com.github.chenzm77.groupbuy.infrastructure.dao.po.ActivityStatsPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ActivityStatsMapper {

    ActivityStatsPO selectByActivityId(@Param("activityId") Long activityId);
    int insertProjectionEvent(@Param("eventType") String eventType,
                              @Param("businessId") String businessId,
                              @Param("createTime") Long createTime);

    void insertOrIgnore(ActivityStatsPO po);

    int increaseActiveTeam(@Param("activityId") Long activityId);

    int increaseJoinedMember(@Param("activityId") Long activityId);

    int markTeamSuccess(@Param("activityId") Long activityId, @Param("teamSize") Integer teamSize);

    int decreaseActiveTeam(@Param("activityId") Long activityId);
}
