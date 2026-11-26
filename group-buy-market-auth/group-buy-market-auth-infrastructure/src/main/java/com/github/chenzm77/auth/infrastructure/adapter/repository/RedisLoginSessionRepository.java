package com.github.chenzm77.auth.infrastructure.adapter.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.auth.domain.model.aggregate.LoginSession;
import com.github.chenzm77.auth.domain.repository.LoginSessionRepository;
import com.github.chenzm77.auth.types.common.Constants.RedisKey;
import lombok.RequiredArgsConstructor;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.redisson.codec.TypedJsonJacksonCodec;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class RedisLoginSessionRepository implements LoginSessionRepository {
    private static final String LOGIN_PREFIX = "auth:login:";
    private static final String CREDENTIAL_PREFIX = "auth:login-credential:";
    private static final String SAVE_LOGIN = loadScript("save-login.lua");
    private static final String REVOKE_LOGIN = loadScript("revoke-login.lua");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypedJsonJacksonCodec LOGIN_CODEC = new TypedJsonJacksonCodec(LoginSession.class);

    private final RedissonClient redis;

    @Override
    public void create(LoginSession login) {
        save(login, "");
    }

    @Override
    public boolean rotate(LoginSession previous, LoginSession renewed) {
        return save(renewed, previous.refreshTokenId());
    }

    @Override
    public LoginSession findByRefreshToken(String refreshTokenId) {
        String loginId = redis.<String>getBucket(credentialIndex(refreshTokenId), StringCodec.INSTANCE).get();
        if (loginId == null) {
            return null;
        }
        LoginSession login = redis.<LoginSession>getBucket(LOGIN_PREFIX + loginId, LOGIN_CODEC).get();
        // 轮换后的旧凭证仍能定位到登录供退出使用，只有当前凭证可以续期。
        return login != null && refreshTokenId.equals(login.refreshTokenId()) ? login : null;
    }

    @Override
    public void revoke(String sessionId, String refreshTokenId) {
        eval(REVOKE_LOGIN, List.of(credentialIndex(refreshTokenId), credentialIndex(sessionId)),
                LOGIN_PREFIX, RedisKey.SESSION_PREFIX);
    }

    private boolean save(LoginSession login, String expectedRefreshToken) {
        var access = new AccessSession(login.sessionId(), login.userId(), login.role());
        List<Object> keys = List.of(
                LOGIN_PREFIX + login.id(),
                RedisKey.SESSION_PREFIX + login.sessionId(),
                credentialIndex(login.sessionId()),
                credentialIndex(login.refreshTokenId()));
        return eval(SAVE_LOGIN, keys,
                encode(login),
                encode(access),
                login.id(),
                LoginSession.SESSION_TTL_SECONDS,
                LoginSession.REFRESH_TOKEN_TTL_SECONDS,
                expectedRefreshToken,
                RedisKey.SESSION_PREFIX);
    }

    private boolean eval(String script, List<Object> keys, Object... arguments) {
        return redis.getScript(StringCodec.INSTANCE)
                .<Boolean>eval(RScript.Mode.READ_WRITE, script, RScript.ReturnType.BOOLEAN, keys, arguments);
    }

    private static String credentialIndex(String credentialId) {
        return CREDENTIAL_PREFIX + credentialId;
    }

    private static String encode(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("无法编码登录记录", exception);
        }
    }

    private static String loadScript(String filename) {
        try {
            return new ClassPathResource("redis/auth/" + filename).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("无法加载登录脚本 " + filename, exception);
        }
    }

    /** 网关直接读取的短期身份记录。 */
    private record AccessSession(String sessionId, long userId, String role) {
    }
}
