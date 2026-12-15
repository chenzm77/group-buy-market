package com.github.chenzm77.rpc.traffic;

import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.config.listener.Listener;
import com.alibaba.nacos.api.exception.NacosException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.SmartInitializingSingleton;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.Executor;

/** 调用端口装配完成后读取初始规则，并订阅后续变更。 */
final class NacosRpcTrafficSubscription implements SmartInitializingSingleton, DisposableBean, Listener {
    private static final Logger log = LoggerFactory.getLogger(NacosRpcTrafficSubscription.class);
    private final ConfigService client;
    private final RpcTrafficRouter router;
    private final String caller;
    private final String group;
    private final String dataId;
    private boolean closed;

    NacosRpcTrafficSubscription(ConfigService client, RpcTrafficRouter router, String caller, String group, String dataId) {
        this.client = client;
        this.router = router;
        this.caller = caller;
        this.group = group;
        this.dataId = dataId;
    }

    @Override
    public synchronized void afterSingletonsInstantiated() {
        try {
            String initial = client.getConfigAndSignListener(dataId, group, 3000, this);
            apply(initial);
        } catch (NacosException | RuntimeException e) {
            destroy();
            throw new IllegalStateException(caller + " 无法启用 RPC 流量配置 " + group + "/" + dataId, e);
        }
    }

    @Override
    public synchronized void receiveConfigInfo(String content) {
        if (closed) {
            return;
        }
        try {
            apply(content);
        } catch (IllegalArgumentException e) {
            log.error("{} 保留上一份 RPC 流量配置 {}/{}，原因: {}", caller, group, dataId, e.getMessage());
        }
    }

    private void apply(String content) {
        router.update(content);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
            log.info("{} 已应用 RPC 流量配置 {}/{} trafficSha256={}", caller, group, dataId,
                    HexFormat.of().formatHex(digest));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("缺少 SHA-256", impossible);
        }
    }

    @Override
    public Executor getExecutor() {
        return null; // 由 Nacos 的监听线程按该 DataId 的变更通知。
    }

    @Override
    public synchronized void destroy() {
        if (!closed) {
            closed = true;
            client.removeListener(dataId, group, this);
        }
    }
}
