package com.github.chenzm77.rpc.traffic;

import org.apache.dubbo.rpc.RpcContext;

import java.util.Map;

/** 按下游服务和当前请求身份选版，所有端口共享同一份规则快照。 */
public final class RpcTrafficRouter {
    private volatile Map<String, TrafficPolicy> policies = Map.of();

    String selectVersion(String serviceName, String baselineVersion) {
        TrafficPolicy policy = policies.get(serviceName);
        if (policy == null) {
            return baselineVersion;
        }
        long userId = policy.canary() == null ? 0 : TrafficPolicy.positiveUserId(
                RpcContext.getServerAttachment().getAttachment("x-gbm-user-id"));
        return policy.select(serviceName, userId);
    }

    boolean selects(String serviceName, String version, String baseline) {
        TrafficPolicy policy = policies.get(serviceName);
        if (policy == null) return version.equals(baseline);
        return version.equals(policy.defaultVersion())
                || (policy.canary() != null && version.equals(policy.canary().version()));
    }

    void update(String content) {
        policies = TrafficPolicy.parse(content);
    }
}
