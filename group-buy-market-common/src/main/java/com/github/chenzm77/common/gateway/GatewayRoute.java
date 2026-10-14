package com.github.chenzm77.common.gateway;

import java.beans.ConstructorProperties;
import java.util.List;
import java.util.Objects;

/** 网关泛化调用所需的单条契约；不包含实例地址和业务 DTO 的副本。 */
public final class GatewayRoute {
    private final String path;
    private final GatewayHttpMethod httpMethod;
    private final GatewayAccess access;
    private final String interfaceName;
    private final String dubboGroup;
    private final String dubboVersion;
    private final String methodName;
    private final List<String> parameterTypes;

    // 明确 JSON 字段与构造参数的对应关系，让反序列化也经过同一个构造方法。
    @ConstructorProperties({"path", "httpMethod", "access", "interfaceName", "dubboGroup", "dubboVersion",
            "methodName", "parameterTypes"})
    public GatewayRoute(String path, GatewayHttpMethod httpMethod, GatewayAccess access,
                        String interfaceName, String dubboGroup, String dubboVersion,
                        String methodName, List<String> parameterTypes) {
        // 第一版只允许固定路径，暂不支持路径变量、查询串、尾斜杠和通配符。
        if (path == null || !path.matches("/api(?:/[A-Za-z0-9_-]+)+")) {
            throw new IllegalArgumentException("网关路径必须是 /api/ 开头的固定路径：" + path);
        }
        Objects.requireNonNull(httpMethod, "httpMethod");
        Objects.requireNonNull(access, "access");
        requireText(interfaceName, "interfaceName");
        requireText(methodName, "methodName");
        Objects.requireNonNull(dubboGroup, "dubboGroup");
        Objects.requireNonNull(dubboVersion, "dubboVersion");
        if (dubboGroup.contains("${") || dubboVersion.contains("${")) {
            throw new IllegalArgumentException("Dubbo group/version 必须是已解析的导出值");
        }
        parameterTypes = List.copyOf(Objects.requireNonNull(parameterTypes, "parameterTypes"));
        if (parameterTypes.size() > 1) {
            throw new IllegalArgumentException("第一版网关契约只支持零参数或单 DTO 参数");
        }
        parameterTypes.forEach(type -> requireText(type, "parameterType"));
        this.path = path;
        this.httpMethod = httpMethod;
        this.access = access;
        this.interfaceName = interfaceName;
        this.dubboGroup = dubboGroup;
        this.dubboVersion = dubboVersion;
        this.methodName = methodName;
        this.parameterTypes = parameterTypes;
    }

    public String getPath() {
        return path;
    }

    public GatewayHttpMethod getHttpMethod() {
        return httpMethod;
    }

    public GatewayAccess getAccess() {
        return access;
    }

    public String getInterfaceName() {
        return interfaceName;
    }

    public String getDubboGroup() {
        return dubboGroup;
    }

    public String getDubboVersion() {
        return dubboVersion;
    }

    public String getMethodName() {
        return methodName;
    }

    public List<String> getParameterTypes() {
        return parameterTypes;
    }

    public String routeKey() {
        return httpMethod.name() + " " + path;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof GatewayRoute)) return false;
        GatewayRoute that = (GatewayRoute) other;
        return Objects.equals(path, that.path)
                && httpMethod == that.httpMethod
                && access == that.access
                && Objects.equals(interfaceName, that.interfaceName)
                && Objects.equals(dubboGroup, that.dubboGroup)
                && Objects.equals(dubboVersion, that.dubboVersion)
                && Objects.equals(methodName, that.methodName)
                && Objects.equals(parameterTypes, that.parameterTypes);
    }

    @Override
    public int hashCode() {
        return Objects.hash(path, httpMethod, access, interfaceName, dubboGroup, dubboVersion,
                methodName, parameterTypes);
    }

    @Override
    public String toString() {
        return "GatewayRoute[path=" + path + ", httpMethod=" + httpMethod + ", access=" + access
                + ", interfaceName=" + interfaceName + ", dubboGroup=" + dubboGroup
                + ", dubboVersion=" + dubboVersion + ", methodName=" + methodName
                + ", parameterTypes=" + parameterTypes + "]";
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank() || !value.equals(value.trim())) {
            throw new IllegalArgumentException(field + " 必须是非空且无首尾空格的字符串");
        }
    }
}
