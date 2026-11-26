package com.github.chenzm77.auth.infrastructure.adapter.redis;

import org.junit.jupiter.api.Test;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;

import static org.mockito.Mockito.*;

class RedisAccountBanWriterTest {
    @Test
    @SuppressWarnings("unchecked")
    void writesTheGatewayKeyWithoutAnExpiry() {
        var redis = mock(RedissonClient.class);
        RBucket<String> bucket = mock(RBucket.class);
        when(redis.<String>getBucket("auth:banned-user:9007199254740993", StringCodec.INSTANCE)).thenReturn(bucket);

        var writer = new RedisAccountBanWriter(redis);
        writer.markBanned(9007199254740993L);
        writer.markBanned(9007199254740993L);

        verify(bucket, times(2)).set("1");
        verifyNoMoreInteractions(bucket);
    }
}
