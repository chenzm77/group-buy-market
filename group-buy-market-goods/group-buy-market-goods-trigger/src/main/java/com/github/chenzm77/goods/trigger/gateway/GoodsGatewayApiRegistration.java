package com.github.chenzm77.goods.trigger.gateway;

import com.github.chenzm77.gateway.GatewayApiRegistration;
import com.github.chenzm77.goods.trigger.Application;
import com.github.chenzm77.gateway.GatewayApiScanner;
import com.github.chenzm77.gateway.NacosGatewayApiPublisher;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/** 本服务版本的启动注册入口；版本身份由启动类统一声明。 */
@Component
@ConditionalOnProperty(prefix = "gateway-api", name = "enabled", havingValue = "true", matchIfMissing = true)
public class GoodsGatewayApiRegistration extends GatewayApiRegistration {
    public static final String SERVICE_NAME = "group-buy-market-goods";
    // 商品详情由 PUBLIC 改为 OPTIONAL_LOGIN，递增批次才能覆盖已发布的旧清单。

    public GoodsGatewayApiRegistration(ApplicationContext context, GatewayApiScanner scanner,
                                             @Lazy NacosGatewayApiPublisher publisher) {
        super(context, scanner, publisher, SERVICE_NAME, Application.SERVICE_VERSION);
    }
}
