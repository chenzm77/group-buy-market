package com.github.chenzm77.common.gateway;

import java.net.URI;
import java.util.List;
import java.util.Objects;

/** 一个后端只能携带与 type 对应的配置。HTTP 实例注册需提供 serviceVersion 元数据。 */
public record GatewayBackend(String type, Dubbo dubbo, Http http) {
    public GatewayBackend {
        if (!("dubbo".equals(type) && dubbo != null && http == null
                || "http".equals(type) && http != null && dubbo == null))
            throw new IllegalArgumentException("后端协议与配置不一致");
    }

    public record Dubbo(String interfaceName, String dubboGroup, String dubboVersion,
                        String methodName, List<String> parameterTypes, int timeoutMs) {
        public Dubbo {
            if (timeoutMs < 0 || timeoutMs > 300_000)
                throw new IllegalArgumentException("Dubbo 超时应为 0..300000 毫秒");
            for (String value : List.of(interfaceName, methodName)) {
                if (!validText(value)) throw new IllegalArgumentException("Dubbo 接口和方法不能为空");
            }
            Objects.requireNonNull(dubboGroup);
            if (!validText(dubboVersion)) throw new IllegalArgumentException("Dubbo 接口版本无效");
            if (dubboGroup.contains("${") || dubboVersion.contains("${"))
                throw new IllegalArgumentException("Dubbo 坐标包含占位符");
            parameterTypes = List.copyOf(parameterTypes);
            if (parameterTypes.size() > 1 || parameterTypes.stream().anyMatch(v -> !validText(v)))
                throw new IllegalArgumentException("只支持零参数或单 DTO");
        }
    }

    public record Http(String path, String mode, int timeoutMs) {
        public Http {
            if (path == null || !path.startsWith("/") || path.startsWith("//")
                    || path.contains("?") || path.contains("#"))
                throw new IllegalArgumentException("HTTP 目标路径无效");
            if (path.matches(".*[{}*].*")) GatewayRoute.parameters(path);
            else URI.create(path);
            if (!("request".equals(mode) || "stream".equals(mode) || "websocket".equals(mode))
                    || timeoutMs < 1 || timeoutMs > 300000)
                throw new IllegalArgumentException("HTTP 模式或超时无效");
        }
    }

    private static boolean validText(String value) {
        return value != null && !value.isBlank() && value.equals(value.strip());
    }
}
