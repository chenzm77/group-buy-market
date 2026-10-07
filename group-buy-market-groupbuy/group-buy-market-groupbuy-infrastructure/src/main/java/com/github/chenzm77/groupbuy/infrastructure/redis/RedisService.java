package com.github.chenzm77.groupbuy.infrastructure.redis;

import org.redisson.api.RBucket;
import org.redisson.api.RScoredSortedSet;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.util.Collection;
import java.util.concurrent.TimeUnit;

@Component
public class RedisService {

    @Resource
    private RedissonClient redissonClient;

    public <T> T getValue(String key) {
        RBucket<T> bucket = redissonClient.getBucket(key);
        return bucket.get();
    }

    public <T> void setValue(String key, T value, long ttlSeconds) {
        redissonClient.getBucket(key).set(value, ttlSeconds, TimeUnit.SECONDS);
    }

    public boolean delete(String key) { return redissonClient.getBucket(key).delete(); }

    // ===== ZSet for team ranking =====
    public void zAdd(String key, String member, double score) {
        redissonClient.<String>getScoredSortedSet(key).add(score, member);
    }

    public void zRemove(String key, String member) {
        redissonClient.<String>getScoredSortedSet(key).remove(member);
    }

    public void zIncrBy(String key, String member, double delta) {
        redissonClient.<String>getScoredSortedSet(key).addScore(member, delta);
    }

    public Collection<String> zRange(String key, int start, int end) {
        RScoredSortedSet<String> set = redissonClient.getScoredSortedSet(key);
        return set.valueRange(start, end);
    }
}