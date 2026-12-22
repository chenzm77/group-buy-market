package com.github.chenzm77.gateway;

import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.exception.NacosException;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.github.chenzm77.common.gateway.GatewayRoute;
import com.github.chenzm77.common.gateway.GatewayApiManifest;
import com.github.chenzm77.common.gateway.GatewayApiCatalog;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** 先发布不可变版本契约，再 CAS 合并发现目录；没有选主或实例退出删除。 */
public class NacosGatewayApiPublisher {
    // Nacos 2.5.1：配置不存在时 INSERT；存在时按 MD5 条件 UPDATE。
    // 此非空、非 MD5 值永不匹配已有配置，只允许首次 INSERT；不能使用空字符串。
    // 并发 INSERT 的唯一键冲突通过重新读取处理。升级 Nacos 时需复验该行为。
    static final String CREATE_ONLY_MD5 = "__create_only__";
    // 旧清单未声明 host。继续省略空值，避免无关的契约变更。
    private interface RouteJson {
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        String getHost();
    }

    private static final ObjectMapper JSON = new ObjectMapper()
            .addMixIn(GatewayRoute.class, RouteJson.class)
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private final ConfigService client;
    private final String group;
    private final long timeoutMs;
    private final int maxAttempts;
    private final long retryIntervalMs;

    public NacosGatewayApiPublisher(ConfigService client, String group, long timeoutMs,
                                    int maxAttempts, long retryIntervalMs) {
        if (group == null || group.isBlank() || timeoutMs <= 0 || maxAttempts < 1 || retryIntervalMs < 0) {
            throw new IllegalArgumentException("无效的网关目录发布参数");
        }
        this.client = java.util.Objects.requireNonNull(client, "client");
        this.group = group;
        this.timeoutMs = timeoutMs;
        this.maxAttempts = maxAttempts;
        this.retryIntervalMs = retryIntervalMs;
    }

    public PublicationResult publish(GatewayApiManifest local) {
        java.util.Objects.requireNonNull(local, "local");
        PublicationResult result = publishManifest(local);
        // 即使契约已存在也要登记，修复“契约成功、上次目录登记失败”的情况。
        registerCatalog(local.dataId());
        return result;
    }

    private PublicationResult publishManifest(GatewayApiManifest local) {
        String content = encode(local);
        boolean creationAcknowledged = false;
        NacosException lastFailure = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                String existingJson = client.getConfig(local.dataId(), group, timeoutMs);
                if (existingJson == null && client.publishConfigCas(
                        local.dataId(), group, content, CREATE_ONLY_MD5, "json")) {
                    creationAcknowledged = true;
                    // 真实 Nacos 2.5.1 embedded 首次 INSERT 竞争可能报告成功但由其他副本获胜。
                    // 必须读回确认；缓存尚未可见时走下一次重试，不能仅信发布返回值。
                    existingJson = client.getConfig(local.dataId(), group, timeoutMs);
                }
                if (existingJson != null) {
                    GatewayApiManifest existing = decode(existingJson);
                    if (!local.equals(existing)) {
                        throw new IllegalStateException("同一服务版本的契约不一致，拒绝覆盖：" + local.dataId());
                    }
                    return creationAcknowledged ? PublicationResult.PUBLISHED : PublicationResult.ALREADY_CURRENT;
                }
                // 其他副本可能刚完成首次创建；重新读取后比较整个契约。
            } catch (NacosException error) {
                lastFailure = error;
                // 包括并发 INSERT 冲突或 ACK 丢失；下一次读取可确认实际结果。
            }
            if (attempt < maxAttempts) pause();
        }
        throw new RetryablePublicationException("版本契约发布失败，已达到重试上限：" + local.dataId(), lastFailure);
    }

    private void registerCatalog(String dataId) {
        NacosException lastFailure = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                String raw = client.getConfig(GatewayApiCatalog.DATA_ID, group, timeoutMs);
                GatewayApiCatalog current = raw == null
                        ? new GatewayApiCatalog(GatewayApiCatalog.SCHEMA_VERSION, java.util.List.of())
                        : decodeCatalog(raw);
                if (current.getDataIds().contains(dataId)) return;
                GatewayApiCatalog merged = current.including(dataId);
                String expectedMd5 = raw == null ? CREATE_ONLY_MD5 : md5(raw);
                if (client.publishConfigCas(GatewayApiCatalog.DATA_ID, group, encode(merged), expectedMd5, "json")) {
                    String confirmed = client.getConfig(GatewayApiCatalog.DATA_ID, group, timeoutMs);
                    if (confirmed != null && decodeCatalog(confirmed).getDataIds().contains(dataId)) return;
                }
                // 其他服务可能同时登记；必须重新读目录再合并，不能重发旧的合并结果。
            } catch (NacosException error) {
                lastFailure = error;
            }
            if (attempt < maxAttempts) pause();
        }
        throw new RetryablePublicationException("版本契约已发布，但总目录登记失败：" + dataId, lastFailure);
    }

    static String encode(Object manifest) {
        try {
            return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(manifest);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("网关目录无法序列化", error);
        }
    }

    static GatewayApiManifest decode(String json) {
        try {
            return JSON.readValue(json, GatewayApiManifest.class);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("现有网关目录非法，拒绝覆盖", error);
        }
    }

    static GatewayApiCatalog decodeCatalog(String json) {
        try {
            return JSON.readValue(json, GatewayApiCatalog.class);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("现有总目录非法或仍是旧协议，拒绝覆盖", error);
        }
    }

    static String md5(String rawContent) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("MD5")
                    .digest(rawContent.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("JDK 缺少 MD5 实现", impossible);
        }
    }

    private void pause() {
        try {
            // catalog 是多服务共写的配置，少量抖动避免同时启动的实例持续同时争抢。
            long jitter = retryIntervalMs == 0 ? 0
                    : java.util.concurrent.ThreadLocalRandom.current().nextLong(Math.min(retryIntervalMs, 1000));
            Thread.sleep(retryIntervalMs);
            if (jitter > 0) Thread.sleep(jitter);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("网关目录发布被中断", error);
        }
    }

    // 网络故障和 CAS 竞争在短重试耗尽后可继续后台恢复。契约冲突和解析错误不能重试。
    static final class RetryablePublicationException extends IllegalStateException {
        RetryablePublicationException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public enum PublicationResult {
        PUBLISHED,
        ALREADY_CURRENT
    }
}
