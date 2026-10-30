package com.github.chenzm77.auth.infrastructure.adapter.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.auth.domain.model.aggregate.AuthSession;
import io.netty.buffer.ByteBuf;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.Codec;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuthSessionRepositoryImplTest {
    @Test
    @SuppressWarnings("unchecked")
    void sessionUsesPlainJsonAndPreservesKeyTtlReadAndDelete() throws Exception {
        RedissonClient redisson = mock(RedissonClient.class);
        RBucket<AuthSession> bucket = mock(RBucket.class);
        when(redisson.<AuthSession>getBucket(anyString(), any(Codec.class))).thenReturn(bucket);
        AuthSessionRepositoryImpl repository = new AuthSessionRepositoryImpl();
        ReflectionTestUtils.setField(repository, "redissonClient", redisson);

        AuthSession session = AuthSession.builder().sessionId("test-session")
                .userId(9007199254740993L).publicUserId("U001").phone("13800000000")
                .nickname("测试").role("ADMIN").loginTime(1700000000L).build();
        repository.saveSession(session, 1800);
        verify(bucket).set(session, 1800, TimeUnit.SECONDS);
        ArgumentCaptor<Codec> codecCaptor = ArgumentCaptor.forClass(Codec.class);
        verify(redisson).getBucket(eq("session:test-session"), codecCaptor.capture());

        // 真正执行生产使用的 codec，而不是假设“Json”名字就等于跨语言 JSON。
        Codec codec = codecCaptor.getValue();
        ByteBuf encoded = codec.getValueEncoder().encode(session);
        try {
            String json = encoded.toString(StandardCharsets.UTF_8);
            var document = new ObjectMapper().readTree(json);
            assertFalse(json.contains("@class"));
            assertFalse(json.contains("com.github"));
            assertEquals("test-session", document.get("sessionId").asText());
            assertTrue(document.get("userId").isIntegralNumber());
            assertEquals(9007199254740993L, document.get("userId").asLong());
            assertEquals("ADMIN", document.get("role").asText());
            assertEquals(session, codec.getValueDecoder().decode(encoded, null));
        } finally {
            encoded.release();
        }

        when(bucket.get()).thenReturn(session, null);
        assertEquals(session, repository.findSession("test-session"));
        assertNull(repository.findSession("test-session"));
        repository.deleteSession("test-session");
        verify(bucket).delete();
        verify(redisson, times(4)).getBucket("session:test-session", codec);
    }
}
