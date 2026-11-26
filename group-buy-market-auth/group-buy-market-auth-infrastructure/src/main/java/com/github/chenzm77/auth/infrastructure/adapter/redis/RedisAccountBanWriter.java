package com.github.chenzm77.auth.infrastructure.adapter.redis;

import com.github.chenzm77.auth.app.port.AccountBanWriter;
import com.github.chenzm77.auth.types.common.Constants;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Component;

@Component
public class RedisAccountBanWriter implements AccountBanWriter {

    private final RedissonClient redis;

    public RedisAccountBanWriter(RedissonClient redis) {
        this.redis = redis;
    }

    @Override
    public void markBanned(long userId) {
        redis.<String>getBucket(Constants.RedisKey.BANNED_USER_PREFIX + userId, StringCodec.INSTANCE).set("1");
    }
}
