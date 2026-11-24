package com.github.chenzm77.inventory.infrastructure.adapter.acl;

import com.github.chenzm77.inventory.domain.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.order.api.IOrderService;
import com.github.chenzm77.rpc.traffic.VersionedDubboReferences;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static com.github.chenzm77.rpc.traffic.ReferenceOptions.DEFAULTS;

@Configuration(proxyBeanMethods = false)
public class RpcClientConfiguration {
    @Bean
    OrderCreationDecisionProvider orderCreationDecisionProvider(VersionedDubboReferences references) {
        return new OrderCreationDecisionProviderImpl(references.bind(
                "group-buy-market-order", "1.0.0", IOrderService.class, DEFAULTS.withTimeoutAndRetries(3000, 2)));
    }
}
