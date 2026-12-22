package com.github.chenzm77.common.gateway;

import java.beans.ConstructorProperties;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Objects;

/** 对外 HTTP 路由；协议坐标与处理方案分别保存在 backend、behavior。 */
public final class GatewayRoute {
    private final String host;
    private final String path;
    private final GatewayHttpMethod httpMethod;
    private final GatewayAccess access;
    private final GatewayBackend backend;
    private final GatewayBehavior behavior;

    public GatewayRoute(String path, GatewayHttpMethod httpMethod, GatewayAccess access,
                        GatewayBackend backend, GatewayBehavior behavior) {
        this("", path, httpMethod, access, backend, behavior);
    }

    @ConstructorProperties({"host", "path", "httpMethod", "access", "backend", "behavior"})
    public GatewayRoute(String host, String path, GatewayHttpMethod httpMethod, GatewayAccess access,
                        GatewayBackend backend, GatewayBehavior behavior) {
        this.host = Objects.requireNonNullElse(host, "");
        if (!this.host.isEmpty()) {
            for (String label : host.split("\\.", -1)) {
                if (host.length() > 253 || !label.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?"))
                    throw new IllegalArgumentException("host 需要小写域名且不含端口");
            }
        }
        Set<String> params = parameters(path);
        if (backend.http() == null && !params.isEmpty())
            throw new IllegalArgumentException("动态路径只用于 HTTP 后端");
        if (backend.http() != null) {
            String target = backend.http().path();
            if ((!params.isEmpty() || target.matches(".*[{}*].*")) && !parameters(target).equals(params))
                throw new IllegalArgumentException("上游路径必须保留全部参数和 **");
        }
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

    static Set<String> parameters(String path) {
        if (path == null || !path.startsWith("/"))
            throw new IllegalArgumentException("路由必须以 / 开头");
        if (path.equals("/")) return Set.of();
        Set<String> names = new HashSet<>();
        String[] parts = path.substring(1).split("/", -1);
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.equals("**") && i == parts.length - 1) names.add(part);
            else if (part.matches("\\{[A-Za-z_][A-Za-z0-9_]*}") && names.add(part)) continue;
            else if (part.equals(".") || part.equals("..") || !part.matches("[a-zA-Z0-9._~-]+"))
                throw new IllegalArgumentException("非法或重复的路径段: " + part);
        }
        return names;
    }

    public String getHost() { return host; }
    public String getPath() { return path; }
    public GatewayHttpMethod getHttpMethod() { return httpMethod; }
    public GatewayAccess getAccess() { return access; }
    public GatewayBackend getBackend() { return backend; }
    public GatewayBehavior getBehavior() { return behavior; }
    public String routeKey() { return (host.isEmpty() ? "" : host + " ") + httpMethod.name() + " " + path; }

    @Override
    public boolean equals(Object other) {
        return other instanceof GatewayRoute r && host.equals(r.host) && Objects.equals(path, r.path) && httpMethod == r.httpMethod
                && access == r.access && Objects.equals(backend, r.backend) && Objects.equals(behavior, r.behavior);
    }

    @Override
    public int hashCode() { return Objects.hash(host, path, httpMethod, access, backend, behavior); }

    @Override
    public String toString() { return "GatewayRoute[" + routeKey() + ", backend=" + backend + ", behavior=" + behavior + "]"; }
}
