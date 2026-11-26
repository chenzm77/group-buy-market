package com.github.chenzm77.auth.infrastructure.adapter.redis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.auth.domain.model.aggregate.LoginSession;
import com.github.chenzm77.auth.domain.model.vo.UserPrincipal;
import com.github.chenzm77.auth.infrastructure.adapter.repository.RedisLoginSessionRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.redisson.config.Config;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "AUTH_TEST_REDIS_ADDRESS", matches = "redis://.+")
class RedisLoginSessionRepositoryTest {
    private static final UserPrincipal ACCOUNT = UserPrincipal.builder().userId(9007199254740993L).role("ADMIN").build();
    private static RedissonClient redis;
    private static RedisLoginSessionRepository repository;

    @BeforeAll
    static void connect() {
        Config config = new Config().setThreads(2).setNettyThreads(2);
        config.useSingleServer().setAddress(System.getenv("AUTH_TEST_REDIS_ADDRESS"))
                .setConnectionMinimumIdleSize(1).setConnectionPoolSize(2);
        redis = Redisson.create(config);
        repository = new RedisLoginSessionRepository(redis);
    }

    @AfterAll
    static void disconnect() {
        if (redis != null) {
            redis.shutdown();
        }
    }

    @Test
    void refreshIsSingleUseAndKeepsTheGatewaySessionFormat() throws Exception {
        LoginSession initial = LoginSession.start(ACCOUNT);
        repository.create(initial);
        assertEquals(initial, repository.findByRefreshToken(initial.refreshTokenId()));
        var session = new ObjectMapper().readTree(accessSession(initial));
        assertEquals(3, session.size());
        assertEquals(initial.sessionId(), session.get("sessionId").asText());
        assertTrue(session.get("userId").isIntegralNumber());
        assertEquals(9007199254740993L, session.get("userId").asLong());
        assertEquals("ADMIN", session.get("role").asText());

        var start = new CountDownLatch(1);
        try (var threads = Executors.newFixedThreadPool(2)) {
            Callable<LoginSession> refresh = () -> {
                LoginSession renewed = initial.renew(ACCOUNT);
                start.await();
                return repository.rotate(initial, renewed) ? renewed : null;
            };
            var left = threads.submit(refresh);
            var right = threads.submit(refresh);
            start.countDown();
            LoginSession leftResult = left.get();
            LoginSession rightResult = right.get();
            assertTrue((leftResult == null) != (rightResult == null));
            LoginSession winner = leftResult == null ? rightResult : leftResult;

            assertNull(accessSession(initial));
            assertNull(repository.findByRefreshToken(initial.refreshTokenId()));
            assertNotNull(accessSession(winner));

            repository.revoke(initial.sessionId(), "");
            assertNull(accessSession(winner));
            assertNull(repository.findByRefreshToken(winner.refreshTokenId()));
        }
    }

    @Test
    void logoutBeforeRefreshPreventsNewCredentialsAndKeepsOtherLogins() {
        LoginSession current = LoginSession.start(ACCOUNT);
        LoginSession other = LoginSession.start(ACCOUNT);
        repository.create(current);
        repository.create(other);

        repository.revoke("", current.refreshTokenId());

        assertFalse(repository.rotate(current, current.renew(ACCOUNT)));
        assertNull(accessSession(current));
        assertNull(repository.findByRefreshToken(current.refreshTokenId()));
        assertNotNull(accessSession(other));
        repository.revoke(other.sessionId(), "");
    }

    @Test
    void aTokenOutsideTheCurrentLoginModelCannotRenewCredentials() {
        String token = UUID.randomUUID().toString();
        var oldKey = redis.<String>getBucket("refresh_token:" + token, StringCodec.INSTANCE);
        oldKey.set("old-format", Duration.ofMinutes(1));
        try {
            assertNull(repository.findByRefreshToken(token));
        } finally {
            oldKey.delete();
        }
    }

    private String accessSession(LoginSession login) {
        return redis.<String>getBucket("session:" + login.sessionId(), StringCodec.INSTANCE).get();
    }
}
