package com.github.chenzm77.groupbuy.app.port;

import java.util.List;

public interface TeamRankingRepository {
    List<Long> getTopTeamIds(Long activityId, int limit);

    // score 为空表示移除。版本一并保存，避免迟到的更新覆盖最新结果。
    void apply(Long activityId, Long teamId, long version, Integer score);
}
