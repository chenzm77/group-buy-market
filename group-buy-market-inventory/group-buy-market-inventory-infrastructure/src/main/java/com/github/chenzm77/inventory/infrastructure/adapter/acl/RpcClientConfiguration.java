package com.github.chenzm77.inventory.infrastructure.adapter.acl;

import com.github.chenzm77.inventory.domain.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.order.api.v1_0_0.IOrderService;
import com.github.chenzm77.rpc.traffic.RpcTrafficRouter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.util.Map;

/** 每个端口登记其支持的下游契约，业务注入的端口在调用时选版。 */
@Configuration(proxyBeanMethods = false)
public class RpcClientConfiguration {
    @Bean
    @Primary
    OrderCreationDecisionProvider orderCreationDecisionProvider(RpcTrafficRouter router, OrderCreationDecisionProviderImpl v1_0_0) {
        RpcTrafficRouter.Target<OrderCreationDecisionProvider> target = router.bind("group-buy-market-order",
                IOrderService.VERSION, Map.of(IOrderService.VERSION, v1_0_0));
        return orderId -> target.current().query(orderId);
    }
}
