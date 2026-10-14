package com.github.chenzm77.inventory.trigger.gateway;

import com.github.chenzm77.gateway.GatewayApiRegistration;
import com.github.chenzm77.gateway.GatewayApiScanner;
import com.github.chenzm77.gateway.NacosGatewayApiPublisher;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/** 本服务的启动注册入口；接口契约变更时随代码递增发布批次。 */
@Component
@ConditionalOnProperty(prefix = "gateway-api", name = "enabled", havingValue = "true", matchIfMissing = true)
public class InventoryGatewayApiRegistration extends GatewayApiRegistration {
    public static final String SERVICE_NAME = "group-buy-market-inventory";
    public static final long RELEASE_REVISION = 1;

    public InventoryGatewayApiRegistration(ApplicationContext context, GatewayApiScanner scanner,
                                             @Lazy NacosGatewayApiPublisher publisher) {
        super(context, scanner, publisher, SERVICE_NAME, RELEASE_REVISION);
    }
}
