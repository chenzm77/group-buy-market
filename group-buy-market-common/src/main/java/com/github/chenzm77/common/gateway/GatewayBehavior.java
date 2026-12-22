package com.github.chenzm77.common.gateway;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 组件列表有序；各阶段的整体顺序由网关保证。 */
public record GatewayBehavior(String requestAdapter, String responseAdapter, String errorAdapter,
                              List<Component> afterAuthorize, List<Component> beforeInvoke, List<Component> response) {
    public GatewayBehavior {
        for (String name : List.of(requestAdapter, responseAdapter, errorAdapter)) {
            if (name.isBlank() || !name.equals(name.strip()))
                throw new IllegalArgumentException("适配器名称不能为空或含首尾空白");
        }
        afterAuthorize = List.copyOf(afterAuthorize);
        beforeInvoke = List.copyOf(beforeInvoke);
        response = List.copyOf(response);
    }

    public static GatewayBehavior httpForward() {
        return new GatewayBehavior("http-forward.v1", "http-forward.v1", "json-error.v1", List.of(), List.of(), List.of());
    }

    public static GatewayBehavior defaults() {
        return new GatewayBehavior("single-dto.v1", "json.v1", "json-error.v1", List.of(), List.of(), List.of());
    }

    public record Component(String name, Map<String, Object> config) {
        public Component {
            if (name == null || name.isBlank() || !name.equals(name.strip()))
                throw new IllegalArgumentException("组件名称不能为空或含首尾空白");
            config = copyObject(Objects.requireNonNull(config));
        }
    }

    private static Map<String, Object> copyObject(Map<?, ?> input) {
        Map<String, Object> result = new LinkedHashMap<>();
        input.forEach((key, value) -> {
            if (!(key instanceof String name)) throw new IllegalArgumentException("组件配置键必须是字符串");
            result.put(name, copyValue(value));
        });
        return Collections.unmodifiableMap(result);
    }

    private static Object copyValue(Object value) {
        if (value instanceof Map<?, ?> map) return copyObject(map);
        if (value instanceof List<?> list) return list.stream().map(GatewayBehavior::copyValue).toList();
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean) return value;
        throw new IllegalArgumentException("组件配置只能包含 JSON 值");
    }
}
