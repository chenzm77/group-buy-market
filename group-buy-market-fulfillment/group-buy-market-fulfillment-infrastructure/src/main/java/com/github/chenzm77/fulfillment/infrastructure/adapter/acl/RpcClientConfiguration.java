package com.github.chenzm77.fulfillment.infrastructure.adapter.acl;

import com.github.chenzm77.fulfillment.domain.acl.OrderProvider;
import com.github.chenzm77.order.api.IOrderService;
import com.github.chenzm77.rpc.traffic.VersionedDubboReferences;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static com.github.chenzm77.rpc.traffic.ReferenceOptions.SKIP_PROVIDER_CHECK;

@Configuration(proxyBeanMethods = false)
public class RpcClientConfiguration {
    @Bean
    OrderProvider orderProvider(VersionedDubboReferences references) {
        return new OrderProviderImpl(references.bind(
                "group-buy-market-order", "1.0.0", IOrderService.class, SKIP_PROVIDER_CHECK));
    }
}
