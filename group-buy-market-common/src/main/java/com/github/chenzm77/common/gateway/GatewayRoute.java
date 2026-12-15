package com.github.chenzm77.common.gateway;

import java.beans.ConstructorProperties;
import java.util.List;
import java.util.Objects;

/** 对外 HTTP 路由；协议坐标与处理方案分别保存在 backend、behavior。 */
public final class GatewayRoute {
    private final String path;
    private final GatewayHttpMethod httpMethod;
    private final GatewayAccess access;
    private final GatewayBackend backend;
    private final GatewayBehavior behavior;

    @ConstructorProperties({"path", "httpMethod", "access", "backend", "behavior"})
    public GatewayRoute(String path, GatewayHttpMethod httpMethod, GatewayAccess access,
                        GatewayBackend backend, GatewayBehavior behavior) {
        if (path == null || !path.matches("/api(?:/[A-Za-z0-9_-]+)+"))
            throw new IllegalArgumentException("网关路径必须是 /api/ 开头的固定路径");
        this.path = path;
        this.httpMethod = Objects.requireNonNull(httpMethod);
        this.access = Objects.requireNonNull(access);
        this.backend = Objects.requireNonNull(backend);
        this.behavior = Objects.requireNonNull(behavior);
    }

    public GatewayRoute(String path, GatewayHttpMethod method, GatewayAccess access, String api,
                        String group, String version, String rpcMethod, List<String> types) {
        this(path, method, access, new GatewayBackend("dubbo",
                new GatewayBackend.Dubbo(api, group, version, rpcMethod, types, 0), null), GatewayBehavior.defaults());
    }

    public String getPath() { return path; }
    public GatewayHttpMethod getHttpMethod() { return httpMethod; }
    public GatewayAccess getAccess() { return access; }
    public GatewayBackend getBackend() { return backend; }
    public GatewayBehavior getBehavior() { return behavior; }
    public String routeKey() { return httpMethod.name() + " " + path; }

    @Override
    public boolean equals(Object other) {
        return other instanceof GatewayRoute r && Objects.equals(path, r.path) && httpMethod == r.httpMethod
                && access == r.access && Objects.equals(backend, r.backend) && Objects.equals(behavior, r.behavior);
    }

    @Override
    public int hashCode() { return Objects.hash(path, httpMethod, access, backend, behavior); }

    @Override
    public String toString() { return "GatewayRoute[" + routeKey() + ", backend=" + backend + ", behavior=" + behavior + "]"; }
}
