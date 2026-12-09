package com.github.chenzm77.cache;

import java.time.Duration;
import java.util.List;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.api.options.OptionalOptions;
import org.redisson.client.codec.StringCodec;

/** 一个 key 存放快照 JSON 或短期加载标记，只有持有原标记的请求可以回填。 */
public class RedisCacheEntries {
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

    public RedisCacheEntries(RedissonClient client) {
        redis = client.getScript(OptionalOptions.defaults().codec(StringCodec.INSTANCE)
                .timeout(Duration.ofMillis(150)).retryAttempts(0));
    }

    public String readOrClaim(String key, String marker) {
        return redis.eval(RScript.Mode.READ_WRITE, READ_OR_CLAIM, RScript.ReturnType.VALUE,
                List.of(key), marker, "3000");
    }

    public void fillIfOwner(String key, String marker, String data, Duration ttl) {
        redis.eval(RScript.Mode.READ_WRITE, FILL_IF_OWNER, RScript.ReturnType.INTEGER,
                List.of(key), marker, data, Long.toString(ttl.toMillis()));
    }

    public void deleteIfEqual(String key, String expected) {
        redis.eval(RScript.Mode.READ_WRITE, DELETE_IF_EQUAL, RScript.ReturnType.INTEGER, List.of(key), expected);
    }

    public void invalidate(String key) {
        redis.eval(RScript.Mode.READ_WRITE, "return redis.call('DEL', KEYS[1])", RScript.ReturnType.INTEGER, List.of(key));
    }
}
