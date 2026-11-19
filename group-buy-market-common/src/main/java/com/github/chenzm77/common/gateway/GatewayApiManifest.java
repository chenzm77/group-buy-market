package com.github.chenzm77.common.gateway;

import java.beans.ConstructorProperties;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** 一个服务版本的完整、不可变契约；不同版本分别发布，不比较版本大小。 */
public final class GatewayApiManifest {
    public static final int SCHEMA_VERSION = 3;
    private static final String SERVICE_PATTERN = "[a-z][a-z0-9-]*";
    private static final String VERSION_PATTERN = "[0-9]+\\.[0-9]+\\.[0-9]+(?:-[0-9A-Za-z]+(?:[.-][0-9A-Za-z]+)*)?";

    private final int schemaVersion;
    private final String serviceName;
    private final String serviceVersion;
    private final List<GatewayRoute> routes;

    // 明确 JSON 字段与构造参数的对应关系，保留原有清单校验与初始化逻辑。
    @ConstructorProperties({"schemaVersion", "serviceName", "serviceVersion", "routes"})
    public GatewayApiManifest(int schemaVersion, String serviceName, String serviceVersion,
                              List<GatewayRoute> routes) {
        if (schemaVersion != SCHEMA_VERSION) {
            throw new IllegalArgumentException("不支持的网关目录格式版本：" + schemaVersion);
        }
        dataId(serviceName, serviceVersion); // 先校验版本身份，空路由的内部服务也不能例外。
        routes = List.copyOf(Objects.requireNonNull(routes, "routes")).stream()
                .sorted(Comparator.comparing(GatewayRoute::getPath)
                        .thenComparing(route -> route.getHttpMethod().name())).toList();
        Set<String> keys = new HashSet<>();
        for (GatewayRoute route : routes) {
            if (route.getBackend().dubbo() != null && !serviceVersion.equals(route.getBackend().dubbo().dubboVersion())) {
                throw new IllegalArgumentException("路由 Dubbo version 与服务版本不一致：" + route.routeKey());
            }
            if (!keys.add(route.routeKey())) {
                throw new IllegalArgumentException("本服务存在重复 HTTP 路由：" + route.routeKey());
            }
        }
        this.schemaVersion = schemaVersion;
        this.serviceName = serviceName;
        this.serviceVersion = serviceVersion;
        this.routes = routes;
    }

    public int getSchemaVersion() {
        return schemaVersion;
    }

    public String getServiceName() {
        return serviceName;
    }

    public String getServiceVersion() {
        return serviceVersion;
    }

    public List<GatewayRoute> getRoutes() {
        return routes;
    }

    public String dataId() {
        return dataId(serviceName, serviceVersion);
    }

    public static String dataId(String serviceName, String serviceVersion) {
        if (serviceName == null || !serviceName.matches(SERVICE_PATTERN)) {
            throw new IllegalArgumentException("无效的服务名称：" + serviceName);
        }
        if (serviceVersion == null || serviceVersion.length() > 64 || !serviceVersion.matches(VERSION_PATTERN)) {
            throw new IllegalArgumentException("无效的服务版本，应为 1.0.0 或 1.0.0-rc.1：" + serviceVersion);
        }
        String dataId = serviceName + "-gateway-api-" + serviceVersion + ".json";
        if (dataId.length() > 255) throw new IllegalArgumentException("服务版本 DataId 过长");
        return dataId;
    }

    public static boolean isVersionedDataId(String dataId) {
        if (dataId == null || !dataId.endsWith(".json")) return false;
        int separator = dataId.lastIndexOf("-gateway-api-");
        if (separator < 1) return false;
        try {
            return dataId.equals(dataId(dataId.substring(0, separator),
                    dataId.substring(separator + "-gateway-api-".length(), dataId.length() - 5)));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof GatewayApiManifest)) return false;
        GatewayApiManifest that = (GatewayApiManifest) other;
        return schemaVersion == that.schemaVersion
                && Objects.equals(serviceVersion, that.serviceVersion)
                && Objects.equals(serviceName, that.serviceName)
                && Objects.equals(routes, that.routes);
    }

    @Override
    public int hashCode() {
        return Objects.hash(schemaVersion, serviceName, serviceVersion, routes);
    }

    @Override
    public String toString() {
        return "GatewayApiManifest[schemaVersion=" + schemaVersion + ", serviceName=" + serviceName
                + ", serviceVersion=" + serviceVersion + ", routes=" + routes + "]";
    }
}
