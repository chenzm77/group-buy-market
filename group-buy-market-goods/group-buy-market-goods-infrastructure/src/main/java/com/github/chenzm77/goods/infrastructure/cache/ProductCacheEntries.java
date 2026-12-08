package com.github.chenzm77.goods.infrastructure.cache;

import java.time.Duration;
import java.util.List;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.api.options.OptionalOptions;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Component;

/** 每个 SPU 一个 Redis key，内容是商品 JSON、null 或短期加载标记。 */
@Component
class ProductCacheEntries {
    private static final String READ_OR_CLAIM = """
            local value = redis.call('GET', KEYS[1])
            if value then return value end
            redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[2])
            return ARGV[1]
            """;
    private static final String FILL_IF_OWNER = """
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then return 0 end
            redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])
            return 1
            """;
    private static final String DELETE_IF_EQUAL = """
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then return 0 end
            return redis.call('DEL', KEYS[1])
            """;

    private final RScript redis;

    ProductCacheEntries(RedissonClient client) {
        redis = client.getScript(OptionalOptions.defaults().codec(StringCodec.INSTANCE)
                .timeout(Duration.ofMillis(150)).retryAttempts(0));
    }

    String readOrClaim(String key, String marker) {
        return redis.eval(RScript.Mode.READ_WRITE, READ_OR_CLAIM, RScript.ReturnType.VALUE,
                List.of(key), marker, "3000");
    }

    void fillIfOwner(String key, String marker, String data, Duration ttl) {
        redis.eval(RScript.Mode.READ_WRITE, FILL_IF_OWNER, RScript.ReturnType.INTEGER,
                List.of(key), marker, data, Long.toString(ttl.toMillis()));
    }

    void deleteIfEqual(String key, String expected) {
        redis.eval(RScript.Mode.READ_WRITE, DELETE_IF_EQUAL, RScript.ReturnType.INTEGER, List.of(key), expected);
    }

    void invalidate(String key) {
        redis.eval(RScript.Mode.READ_WRITE, "return redis.call('DEL', KEYS[1])", RScript.ReturnType.INTEGER, List.of(key));
    }
}
