package com.github.chenzm77.order.infrastructure.gateway;

import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.exception.NacosException;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.common.gateway.GatewayApiManifest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** 完整快照 + 发布批次 + CAS。没有选主、定时上报或实例退出时删除配置。 */
public class NacosGatewayApiPublisher {
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES);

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
        if (local.getReleaseRevision() <= 0)
            throw new IllegalArgumentException("不能发布初始化占位版本");
        String content = encode(local);
        NacosException lastFailure = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                String existingJson = client.getConfig(local.dataId(), group, timeoutMs);
                if (existingJson == null || existingJson.isBlank()) {
                    // Nacos 空 MD5 不是“仅不存在时创建”的 CAS；必须由初始化器预建版本 0。
                    throw new IllegalStateException("网关目录占位缺失，请先执行 Nacos 初始化器：" + local.dataId());
                }
                GatewayApiManifest existing = decode(existingJson);
                if (!local.getServiceName().equals(existing.getServiceName())) {
                    throw new IllegalStateException("DataId 的 serviceName 与发布服务不一致：" + local.dataId());
                }
                if (local.getReleaseRevision() < existing.getReleaseRevision()) {
                    return PublicationResult.SKIPPED_NEWER_REVISION;
                }
                if (local.getReleaseRevision() == existing.getReleaseRevision()) {
                    if (local.equals(existing)) return PublicationResult.ALREADY_CURRENT;
                    throw new IllegalStateException("同一发布批次的接口契约不一致：" + local.dataId());
                }
                if (client.publishConfigCas(local.dataId(), group, content, md5(existingJson), "json")) {
                    return PublicationResult.PUBLISHED;
                }
                // 其他实例可能已发布；下一次重新读，比对批次和内容，不盲目重写。
            } catch (NacosException error) {
                lastFailure = error;
                // ACK 丢失也可能已经发布成功，下一次读到相同清单即可收敛。
            }
            if (attempt < maxAttempts) pause();
        }
        throw new IllegalStateException("网关目录发布失败，已达到重试上限：" + local.dataId(), lastFailure);
    }

    static String encode(GatewayApiManifest manifest) {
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
            Thread.sleep(retryIntervalMs);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("网关目录发布被中断", error);
        }
    }

    public enum PublicationResult {
        PUBLISHED,
        ALREADY_CURRENT,
        SKIPPED_NEWER_REVISION }
}
