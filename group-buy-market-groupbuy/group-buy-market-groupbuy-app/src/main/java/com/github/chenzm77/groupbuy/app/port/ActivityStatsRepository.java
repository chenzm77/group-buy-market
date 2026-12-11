package com.github.chenzm77.groupbuy.app.port;

public interface ActivityStatsRepository {
    ActivityStats queryByActivityId(Long activityId);
    void recordConfirmedMember(Long activityId, Long spuId, boolean opened);
    void markTeamSuccess(Long activityId, Integer teamSize);
    void decreaseActiveTeam(Long activityId);
}
