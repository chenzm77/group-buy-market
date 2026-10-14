package com.github.chenzm77.common.gateway;

import java.beans.ConstructorProperties;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** 一个服务的一份完整快照；revision=0 且 routes=[] 仅用于初始化占位。 */
public final class GatewayApiManifest {
    public static final int SCHEMA_VERSION = 1;

    private final int schemaVersion;
    private final String serviceName;
    private final long releaseRevision;
    private final List<GatewayRoute> routes;

    // 明确 JSON 字段与构造参数的对应关系，保留原有清单校验与初始化逻辑。
    @ConstructorProperties({"schemaVersion", "serviceName", "releaseRevision", "routes"})
    public GatewayApiManifest(int schemaVersion, String serviceName, long releaseRevision,
                              List<GatewayRoute> routes) {
        if (schemaVersion != SCHEMA_VERSION) {
            throw new IllegalArgumentException("不支持的网关目录格式版本：" + schemaVersion);
        }
        if (serviceName == null || !serviceName.matches("[a-z][a-z0-9-]*")) {
            throw new IllegalArgumentException("无效的服务名称：" + serviceName);
        }
        if (releaseRevision < 0) throw new IllegalArgumentException("发布批次不能为负数");
        routes = List.copyOf(Objects.requireNonNull(routes, "routes")).stream()
                .sorted(Comparator.comparing(GatewayRoute::getPath)
                        .thenComparing(route -> route.getHttpMethod().name())).toList();
        if (releaseRevision == 0 && !routes.isEmpty()) {
            throw new IllegalArgumentException("初始化占位清单不能包含路由");
        }
        Set<String> keys = new HashSet<>();
        for (GatewayRoute route : routes) {
            if (!keys.add(route.routeKey())) {
                throw new IllegalArgumentException("本服务存在重复 HTTP 路由：" + route.routeKey());
            }
        }
        this.schemaVersion = schemaVersion;
        this.serviceName = serviceName;
        this.releaseRevision = releaseRevision;
        this.routes = routes;
    }

    public int getSchemaVersion() {
        return schemaVersion;
    }

    public String getServiceName() {
        return serviceName;
    }

    public long getReleaseRevision() {
        return releaseRevision;
    }

    public List<GatewayRoute> getRoutes() {
        return routes;
    }

    public String dataId() {
        return serviceName + "-gateway-api.json";
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof GatewayApiManifest)) return false;
        GatewayApiManifest that = (GatewayApiManifest) other;
        return schemaVersion == that.schemaVersion
                && releaseRevision == that.releaseRevision
                && Objects.equals(serviceName, that.serviceName)
                && Objects.equals(routes, that.routes);
    }

    @Override
    public int hashCode() {
        return Objects.hash(schemaVersion, serviceName, releaseRevision, routes);
    }

    @Override
    public String toString() {
        return "GatewayApiManifest[schemaVersion=" + schemaVersion + ", serviceName=" + serviceName
                + ", releaseRevision=" + releaseRevision + ", routes=" + routes + "]";
    }
}
