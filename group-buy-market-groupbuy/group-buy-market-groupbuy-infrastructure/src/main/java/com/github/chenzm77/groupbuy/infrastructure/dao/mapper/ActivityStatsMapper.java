package com.github.chenzm77.groupbuy.infrastructure.dao.mapper;

import com.github.chenzm77.groupbuy.infrastructure.dao.po.ActivityStatsPO;
import org.apache.ibatis.annotations.Param;
import java.util.List;

public interface ActivityStatsMapper {

    ActivityStatsPO selectByActivityId(@Param("activityId") Long activityId);

    void stage(@Param("teamId") Long teamId, @Param("activityId") Long activityId, @Param("spuId") Long spuId,
               @Param("active") int active, @Param("joined") int joined,
               @Param("success") int success, @Param("members") int members);

    List<Long> lockPending(@Param("limit") int limit);
    void mergePending(@Param("ids") List<Long> ids);
    int deletePending(@Param("ids") List<Long> ids);
}
