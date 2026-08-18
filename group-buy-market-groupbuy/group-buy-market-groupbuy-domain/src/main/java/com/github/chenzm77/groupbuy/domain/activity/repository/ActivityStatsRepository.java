package com.github.chenzm77.groupbuy.domain.activity.repository;

import com.github.chenzm77.groupbuy.domain.activity.model.ActivityStats;

/**
 * 活动动态统计仓储接口（CQRS 读模型）。
 * group_buy_activity_stats 表。
 */
public interface ActivityStatsRepository {

    ActivityStats queryByActivityId(Long activityId);

    /** 统计投影的业务幂等门；首次记录返回 true。 */
    boolean tryRecordProjectionEvent(String eventType, String businessId);

    void initIfAbsent(Long activityId, Long spuId);

    void increaseActiveTeam(Long activityId);

    void increaseJoinedMember(Long activityId);

    void markTeamSuccess(Long activityId, Integer teamSize);

    void decreaseActiveTeam(Long activityId);
}
