package com.github.chenzm77.rpc.traffic;

import org.apache.dubbo.rpc.RpcContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 每个调用方一份规则；每个下游端口显式登记自己能调用的契约版本。 */
public final class RpcTrafficRouter {
    private final List<Target<?>> targets = new ArrayList<>();
    private volatile Map<String, TrafficPolicy> policies = Map.of();

    public synchronized <T> Target<T> bind(String serviceName, String baselineVersion, Map<String, T> adapters) {
        Target<T> target = new Target<>(serviceName, baselineVersion, Map.copyOf(adapters));
        adapters.keySet().forEach(version -> TrafficPolicy.version(serviceName, version));
        target.requireVersion(baselineVersion);
        target.validate(policies.get(serviceName));
        targets.add(target);
        return target;
    }

    synchronized void update(String content) {
        Map<String, TrafficPolicy> next = TrafficPolicy.parse(content);
        for (Target<?> target : targets) {
            target.validate(next.get(target.serviceName));
        }
        policies = next;
    }

    public final class Target<T> {
        private final String serviceName;
        private final String baselineVersion;
        private final Map<String, T> adapters;

        private Target(String serviceName, String baselineVersion, Map<String, T> adapters) {
            this.serviceName = serviceName;
            this.baselineVersion = baselineVersion;
            this.adapters = adapters;
        }

        /** 在发起 RPC 的线程上读取入站身份；后台任务与匿名请求使用默认版。 */
        public T current() {
            TrafficPolicy policy = policies.get(serviceName);
            String version = baselineVersion;
            if (policy != null) {
                long userId = policy.canary() == null ? 0 : TrafficPolicy.positiveUserId(
                        RpcContext.getServerAttachment().getAttachment("x-gbm-user-id"));
                version = policy.select(serviceName, userId);
            }
            return adapters.get(version);
        }

        private void validate(TrafficPolicy policy) {
            if (policy != null) {
                requireVersion(policy.defaultVersion());
                if (policy.canary() != null) {
                    requireVersion(policy.canary().version());
                }
            }
        }

        private void requireVersion(String version) {
            if (!adapters.containsKey(version)) {
                throw new IllegalArgumentException(serviceName + " 缺少 " + version + " 的 RPC 适配器，已有 " + adapters.keySet());
            }
        }
    }
}
