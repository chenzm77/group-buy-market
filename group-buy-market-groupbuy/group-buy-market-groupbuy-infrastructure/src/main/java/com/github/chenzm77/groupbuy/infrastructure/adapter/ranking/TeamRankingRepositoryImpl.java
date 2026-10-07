package com.github.chenzm77.groupbuy.infrastructure.adapter.ranking;

import com.github.chenzm77.groupbuy.domain.ranking.repository.TeamRankingRepository;
import com.github.chenzm77.groupbuy.infrastructure.redis.RedisService;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

@Repository
public class TeamRankingRepositoryImpl implements TeamRankingRepository {

    @Resource
    private RedisService redisService;

    private String key(Long activityId) {
        return Constants.RedisKey.ACTIVITY_TEAM_RANK + activityId;
    }

    @Override
    public void addTeam(Long activityId, Long teamId, int remainingPayments) {
        redisService.zAdd(key(activityId), String.valueOf(teamId), remainingPayments);
    }

    @Override
    public void decrementScore(Long activityId, Long teamId) {
        redisService.zIncrBy(key(activityId), String.valueOf(teamId), -1);
    }

    @Override
    public void incrementScore(Long activityId, Long teamId) {
        redisService.zIncrBy(key(activityId), String.valueOf(teamId), 1);
    }

    @Override
    public void removeTeam(Long activityId, Long teamId) {
        redisService.zRemove(key(activityId), String.valueOf(teamId));
    }

    @Override
    public List<Long> getTopTeamIds(Long activityId, int limit) {
        Collection<String> members = redisService.zRange(key(activityId), 0, limit - 1);
        List<Long> ids = new ArrayList<>();
        for (String m : members) {
            ids.add(Long.valueOf(m));
        }
        return ids;
    }
}
