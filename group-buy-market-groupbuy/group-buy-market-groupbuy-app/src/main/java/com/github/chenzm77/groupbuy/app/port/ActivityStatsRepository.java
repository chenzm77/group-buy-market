package com.github.chenzm77.groupbuy.app.port;

public interface ActivityStatsRepository {
    ActivityStats queryByActivityId(Long activityId);
    // 与团状态一起提交，只写本团的统计增量。
    void stageMemberConfirmed(Long teamId, Long activityId, Long spuId, boolean opened);
    void stageTeamSucceeded(Long teamId, Long activityId, Long spuId, int teamSize);
    void stageTeamExpired(Long teamId, Long activityId, Long spuId);

    /** 原子归并一批增量并返回处理的团数。 */
    int flushPending(int limit);
}
