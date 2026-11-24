package com.github.chenzm77.rpc.traffic;

import com.alibaba.cloud.nacos.NacosConfigManager;
import org.apache.dubbo.config.spring.util.DubboBeanUtils;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Lazy;

@AutoConfiguration
public class RpcTrafficAutoConfiguration {
    @Bean
    public RpcTrafficRouter rpcTrafficRouter() {
        return new RpcTrafficRouter();
    }

    @Bean
    @Lazy
    VersionedDubboReferences versionedDubboReferences(RpcTrafficRouter router, BeanFactory beans) {
        return new VersionedDubboReferences(router, DubboBeanUtils.getModuleModel(beans));
    }

    @Bean
    NacosRpcTrafficSubscription rpcTrafficSubscription(
            NacosConfigManager nacos,
            RpcTrafficRouter router,
            @Value("${spring.application.name}")
            String caller,
            @Value("${spring.nacos.config.group:GROUP_BUY_MARKET}")
            String group,
            @Value("${rpc.traffic.data-id:group-buy-market-gateway-traffic.json}")
            String dataId) {
        return new NacosRpcTrafficSubscription(nacos.getConfigService(), router, caller, group, dataId);
    }
}
