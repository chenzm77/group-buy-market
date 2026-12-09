package com.github.chenzm77.cache;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;
import org.redisson.client.RedisException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 有界回源，空值和正常快照使用业务指定的 TTL。 */
public class RedisSnapshotCache<T> {
    private static final Logger log = LoggerFactory.getLogger(RedisSnapshotCache.class);
    private static final String LOADING = "loading:";
    private static final Duration WAIT_LIMIT = Duration.ofMillis(400);
    private static final JsonMapper JSON = JsonMapper.builder()
            .visibility(PropertyAccessor.ALL, JsonAutoDetect.Visibility.NONE)
            .visibility(PropertyAccessor.FIELD, JsonAutoDetect.Visibility.ANY)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    private final RedisCacheEntries entries;
    private final Class<T> type;
    private final Semaphore databaseSlots;
    private final Supplier<? extends RuntimeException> busy;
    private final Function<T, Duration> lifetime;

    public RedisSnapshotCache(RedisCacheEntries entries, Class<T> type, int maxLoads,
                              Supplier<? extends RuntimeException> busy, Function<T, Duration> lifetime) {
        if (maxLoads < 1) throw new IllegalArgumentException("maxLoads 必须大于零");
        this.entries = entries;
        this.type = type;
        this.databaseSlots = new Semaphore(maxLoads);
        this.busy = busy;
        this.lifetime = lifetime;
    }

    public T read(String key, Supplier<T> loader) {
        String marker = LOADING + UUID.randomUUID();
        long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
        do {
            String value;
            try {
                value = entries.readOrClaim(key, marker);
            } catch (RedisException unavailable) {
                // Redis 故障时与正常回填共享回源配额，避免详情流量耗尽数据库连接。
                log.debug("缓存读取失败，限流回源 key={}", key, unavailable);
                return loadSnapshot(loader);
            }
            if (marker.equals(value)) {
                return loadAndFill(key, marker, loader);
            }
            if (!value.startsWith(LOADING)) {
                try {
                    return JSON.readValue(value, type);
                } catch (JsonProcessingException malformed) {
                    log.warn("缓存内容无效 key={}", key);
                    discardIfUnchanged(key, value);
                }
            }
            try {
                long backoff = TimeUnit.MILLISECONDS.toNanos(ThreadLocalRandom.current().nextLong(15, 35));
                TimeUnit.NANOSECONDS.sleep(Math.min(backoff, deadline - System.nanoTime()));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw busy.get();
            }
        } while (System.nanoTime() < deadline);
        throw busy.get();
    }

    private T loadAndFill(String key, String marker, Supplier<T> loader) {
        T snapshot;
        try {
            snapshot = loadSnapshot(loader);
        } catch (RuntimeException failure) {
            discardIfUnchanged(key, marker);
            throw failure;
        }
        try {
            Duration ttl = lifetime.apply(snapshot);
            entries.fillIfOwner(key, marker, JSON.writeValueAsString(snapshot), ttl);
        } catch (JsonProcessingException encodingFailure) {
            discardIfUnchanged(key, marker);
            log.warn("缓存编码失败 key={}", key, encodingFailure);
        } catch (RedisException unavailable) {
            // MySQL 的读取已成功，本次请求仍能使用结果；加载标记会自行到期。
            log.debug("缓存回填失败 key={}", key, unavailable);
        }
        return snapshot;
    }

    private T loadSnapshot(Supplier<T> loader) {
        if (!databaseSlots.tryAcquire()) {
            throw busy.get();
        }
        try {
            return loader.get();
        } finally {
            databaseSlots.release();
        }
    }

    private void discardIfUnchanged(String key, String expected) {
        try {
            entries.deleteIfEqual(key, expected);
        } catch (RedisException unavailable) {
            log.debug("缓存清理失败 key={}", key, unavailable);
        }
    }

    public void invalidate(String key) {
        entries.invalidate(key);
    }
}
