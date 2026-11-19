package com.github.chenzm77.gateway;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayApiManifest;
import com.github.chenzm77.common.gateway.GatewayBackend;
import com.github.chenzm77.common.gateway.GatewayBehavior;
import com.github.chenzm77.common.gateway.GatewayPlugin;
import com.github.chenzm77.common.gateway.GatewayRoute;
import org.apache.dubbo.common.URL;
import org.apache.dubbo.config.ServiceConfig;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 从 Dubbo 的 ServiceBean 导出信息扫描接口，避免代理类和重复填写 RPC 坐标的问题。 */
public class GatewayApiScanner {

    public GatewayApiManifest scan(Collection<? extends ServiceConfig<?>> services,
                                   String serviceName, String serviceVersion) {
        if (services.isEmpty())
            throw new IllegalStateException("没有发现 Dubbo ServiceBean，拒绝发布空扫描结果");
        GatewayApiManifest.dataId(serviceName, serviceVersion);
        List<GatewayRoute> routes = new ArrayList<>();
        for (ServiceConfig<?> service : services) {
            Class<?> rpcInterface = service.getInterfaceClass();
            if (rpcInterface == null || !rpcInterface.isInterface()) {
                throw new IllegalStateException("无法获取 Dubbo 导出接口：" + service.getInterface());
            }
            List<Method> methods = Arrays.stream(rpcInterface.getMethods())
                    .filter(method -> method.isAnnotationPresent(GatewayApi.class)).toList();
            if (!service.isExported() || service.isUnexported()) {
                throw new IllegalStateException("网关接口尚未完成 Dubbo 导出：" + rpcInterface.getName());
            }
            List<URL> urls = service.getExportedUrls().stream()
                    .filter(url -> "dubbo".equals(url.getProtocol())).toList();
            if (urls.isEmpty()) {
                throw new IllegalStateException("Dubbo 扫描器只支持已导出的 dubbo 协议：" + rpcInterface.getName());
            }
            URL url = urls.getFirst();
            String group = url.getParameter("group", "");
            String version = url.getParameter("version", "");
            // 内部 RPC 同样检查：整个服务导出的接口必须属于同一发布版本。
            if (!serviceVersion.equals(version)) {
                throw new IllegalStateException("实际导出的 Dubbo version 与服务版本不一致："
                        + rpcInterface.getName() + ", expected=" + serviceVersion + ", actual=" + version);
            }
            if (urls.stream().anyMatch(other -> !group.equals(other.getParameter("group", ""))
                    || !version.equals(other.getParameter("version", "")))) {
                throw new IllegalStateException("同一导出接口存在不一致的 group/version：" + rpcInterface.getName());
            }
            for (Method method : methods) {
                validateSignature(method);
                GatewayApi annotation = method.getAnnotation(GatewayApi.class);
                routes.add(new GatewayRoute(annotation.path(), annotation.method(), annotation.access(),
                        new GatewayBackend("dubbo", new GatewayBackend.Dubbo(rpcInterface.getName(), group, version,
                                method.getName(), Arrays.stream(method.getParameterTypes()).map(Class::getName).toList()), null),
                        new GatewayBehavior(annotation.requestAdapter(), annotation.responseAdapter(), annotation.errorAdapter(),
                                components(annotation.afterAuthorize()), components(annotation.beforeInvoke()),
                                components(annotation.responsePlugins()))));
            }
        }
        return new GatewayApiManifest(GatewayApiManifest.SCHEMA_VERSION, serviceName, serviceVersion, routes);
    }

    private static final ObjectMapper JSON = new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private List<GatewayBehavior.Component> components(GatewayPlugin[] plugins) {
        return Arrays.stream(plugins).map(plugin -> {
            try {
                Map<String, Object> config = JSON.readValue(plugin.config(), new TypeReference<Map<String, Object>>() {});
                return new GatewayBehavior.Component(plugin.name(), config);
            } catch (Exception error) {
                throw new IllegalArgumentException("组件参数必须是合法 JSON 对象: " + plugin.name(), error);
            }
        }).toList();
    }

    private void validateSignature(Method method) {
        if (Modifier.isStatic(method.getModifiers()) || method.isVarArgs() || method.getParameterCount() > 1) {
            throw new IllegalArgumentException("网关接口必须是零参数或单 DTO 参数的实例方法：" + method);
        }
        if (method.getParameterCount() == 1) {
            Class<?> type = method.getParameterTypes()[0];
            if (type.isPrimitive() || type.isArray() || type.isInterface()
                    || type.getPackageName().startsWith("java.")) {
                throw new IllegalArgumentException("网关参数必须是业务 DTO：" + method);
            }
        }
    }
}
