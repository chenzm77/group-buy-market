package com.github.chenzm77.rpc.traffic;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** 与网关共享 services 选版规则，HTTP 入口规则由网关处理。 */
record TrafficPolicy(String defaultVersion, Canary canary) {
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private static final Pattern SERVICE = Pattern.compile("[a-z][a-z0-9-]*");
    private static final Pattern VERSION = Pattern.compile("[0-9]+\\.[0-9]+\\.[0-9]+(?:-[0-9A-Za-z]+(?:[.-][0-9A-Za-z]+)*)?");

    record Canary(String version, Set<Long> userIds, int percentage) {}

    String select(String serviceName, long userId) {
        if (userId > 0 && canary != null && (canary.userIds.contains(userId)
                || canary.percentage == 100
                || (canary.percentage > 0 && bucket(serviceName, userId) < canary.percentage * 100))) {
            return canary.version;
        }
        return defaultVersion;
    }

    private static long bucket(String serviceName, long userId) {
        try {
            byte[] input = (serviceName + '\0' + userId).getBytes(StandardCharsets.UTF_8);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(input);
            return Long.remainderUnsigned(ByteBuffer.wrap(digest).getLong(), 10000);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("缺少 SHA-256", e);
        }
    }

    static Map<String, TrafficPolicy> parse(String content) {
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("traffic 缺失或为空");
        }
        JsonNode root;
        try {
            root = JSON.readTree(content);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("traffic JSON 无效", e);
        }
        fields(root, "schemaVersion", "services", "routeOverrides", "gatewayPolicies");
        JsonNode schema = root.path("schemaVersion");
        if (!schema.isInt() || (schema.intValue() != 1 && schema.intValue() != 2)
                || !root.path("services").isObject()) {
            throw new IllegalArgumentException("traffic 需要 schemaVersion 1 或 2 和 services 对象");
        }
        // 网关独占的运行参数与入口规则由网关校验。内部 RPC 仍只读取 services。
        if (root.has("gatewayPolicies") && (schema.intValue() != 2 || !root.get("gatewayPolicies").isArray())) {
            throw new IllegalArgumentException("gatewayPolicies 需要 schemaVersion 2 和数组");
        }
        if (root.has("routeOverrides") && (schema.intValue() != 2 || !root.get("routeOverrides").isArray())) {
            throw new IllegalArgumentException("routeOverrides 需要 schemaVersion 2 和数组");
        }
        Map<String, TrafficPolicy> services = new HashMap<>();
        root.get("services").properties().forEach(entry -> {
            String service = entry.getKey();
            JsonNode policy = entry.getValue();
            fields(policy, "defaultVersion", "canary");
            String baseline = version(service, policy.path("defaultVersion").textValue());
            Canary canary = policy.has("canary") ? parseCanary(service, policy.get("canary"), baseline) : null;
            services.put(service, new TrafficPolicy(baseline, canary));
        });
        return Map.copyOf(services);
    }

    private static Canary parseCanary(String service, JsonNode rule, String baseline) {
        fields(rule, "version", "percentage", "userIds");
        String candidate = version(service, rule.path("version").textValue());
        JsonNode percentage = rule.path("percentage");
        if (candidate.equals(baseline) || !percentage.isInt() || percentage.intValue() < 0
                || percentage.intValue() > 100 || !rule.path("userIds").isArray()) {
            throw new IllegalArgumentException(service + " 灰度版本、percentage 或 userIds 不合法");
        }
        Set<Long> userIds = new HashSet<>();
        for (JsonNode id : rule.get("userIds")) {
            long userId = positiveUserId(id.textValue());
            if (userId == 0 || !userIds.add(userId)) {
                throw new IllegalArgumentException(service + " userIds 需要无重复的正 int64 十进制字符串");
            }
        }
        return new Canary(candidate, Set.copyOf(userIds), percentage.intValue());
    }

    static long positiveUserId(String value) {
        if (value == null || value.isEmpty() || value.charAt(0) < '1' || value.charAt(0) > '9') {
            return 0;
        }
        try {
            long userId = Long.parseLong(value);
            return Long.toString(userId).equals(value) ? userId : 0;
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    static String version(String service, String version) {
        if (!SERVICE.matcher(service).matches() || version == null || version.length() > 64
                || !VERSION.matcher(version).matches() || (service + "-gateway-api-" + version + ".json").length() > 255) {
            throw new IllegalArgumentException("服务名或版本无效: " + service + " / " + version);
        }
        return version;
    }

    private static void fields(JsonNode node, String... allowedFields) {
        if (node == null || !node.isObject()) {
            throw new IllegalArgumentException("traffic 需要 JSON 对象");
        }
        Set<String> allowed = Set.of(allowedFields);
        node.fieldNames().forEachRemaining(name -> {
            if (!allowed.contains(name)) {
                throw new IllegalArgumentException("traffic 未知字段: " + name);
            }
        });
    }
}
