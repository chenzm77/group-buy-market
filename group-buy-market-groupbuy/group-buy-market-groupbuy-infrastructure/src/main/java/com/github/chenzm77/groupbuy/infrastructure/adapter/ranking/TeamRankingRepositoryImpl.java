package com.github.chenzm77.groupbuy.infrastructure.adapter.ranking;

import com.github.chenzm77.groupbuy.app.port.TeamRankingRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class TeamRankingRepositoryImpl implements TeamRankingRepository {
    private static final String UPDATE_TEAM = """
            local version = redis.call('GET', KEYS[2])
            if version and (#version > #ARGV[2] or (#version == #ARGV[2] and version > ARGV[2])) then
                return 0
            end
            if ARGV[3] == '' then
                redis.call('ZREM', KEYS[1], ARGV[1])
            else
                redis.call('ZADD', KEYS[1], ARGV[3], ARGV[1])
                redis.call('EXPIRE', KEYS[1], 86400)
            end
            redis.call('SET', KEYS[2], ARGV[2], 'EX', 86400)
            return 1
            """;

    private final RedissonClient redis;

    @Override
    public List<Long> getTopTeamIds(Long activityId, int limit) {
        return redis.<String>getScoredSortedSet(key(activityId), StringCodec.INSTANCE)
                .valueRange(0, limit - 1).stream().map(Long::valueOf).toList();
    }

    @Override
    public void apply(Long activityId, Long teamId, long version, Integer score) {
        String rankingKey = key(activityId);
        redis.getScript(StringCodec.INSTANCE).eval(RScript.Mode.READ_WRITE, UPDATE_TEAM, RScript.ReturnType.INTEGER,
                List.of(rankingKey, rankingKey + ":team:" + teamId), teamId.toString(),
                Long.toString(version), score == null ? "" : score.toString());
    }

    private String key(Long activityId) {
        // 同一活动的排行榜和版本键共享 Redis Cluster 槽位。
        return "groupbuy:ranking:{" + activityId + "}";
    }
}
