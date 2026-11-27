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

/** 保存登录记录、网关会话，以及从凭证查找登录 ID 的索引。 */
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
        // 空字符串表示首次签发，Lua 直接写入这次登录。
        saveLogin(login, "");
    }

    @Override
    public boolean rotate(LoginSession previous, LoginSession renewed) {
        // Lua 在同一次执行中检查旧凭证是否仍然有效，并替换成新凭证。
        return saveLogin(renewed, previous.refreshTokenId());
    }

    @Override
    public LoginSession findByRefreshToken(String refreshTokenId) {
        String refreshIndexKey = CREDENTIAL_PREFIX + refreshTokenId;
        String loginId = redis.<String>getBucket(refreshIndexKey, StringCodec.INSTANCE).get();
        if (loginId == null) {
            return null;
        }
        LoginSession login = redis.<LoginSession>getBucket(LOGIN_PREFIX + loginId, LOGIN_CODEC).get();
        // 轮换后的旧凭证仍能定位到登录供退出使用，只有当前凭证可以续期。
        return login != null && refreshTokenId.equals(login.refreshTokenId()) ? login : null;
    }

    @Override
    public void revoke(String sessionId, String refreshTokenId) {
        // Lua 优先按刷新凭证定位登录，再尝试短期会话凭证。
        List<Object> credentialKeys = List.of(
                CREDENTIAL_PREFIX + refreshTokenId,
                CREDENTIAL_PREFIX + sessionId);
        RScript script = redis.getScript(StringCodec.INSTANCE);
        script.eval(RScript.Mode.READ_WRITE, REVOKE_LOGIN, RScript.ReturnType.BOOLEAN,
                credentialKeys, LOGIN_PREFIX, RedisKey.SESSION_PREFIX);
    }

    private boolean saveLogin(LoginSession login, String expectedRefreshTokenId) {
        AccessSession accessSession = new AccessSession(login.sessionId(), login.userId(), login.role());
        // 先编码完整登录记录和网关所需的会话，再交给 Lua 一次写入。
        String loginJson = encode(login);
        String sessionJson = encode(accessSession);
        List<Object> keys = List.of(
                LOGIN_PREFIX + login.id(),
                RedisKey.SESSION_PREFIX + login.sessionId(),
                CREDENTIAL_PREFIX + login.sessionId(),
                CREDENTIAL_PREFIX + login.refreshTokenId());

        RScript script = redis.getScript(StringCodec.INSTANCE);
        return script.eval(RScript.Mode.READ_WRITE, SAVE_LOGIN, RScript.ReturnType.BOOLEAN, keys,
                loginJson,
                sessionJson,
                login.id(),
                LoginSession.SESSION_TTL_SECONDS,
                LoginSession.REFRESH_TOKEN_TTL_SECONDS,
                expectedRefreshTokenId,
                RedisKey.SESSION_PREFIX);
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
