package com.github.chenzm77.order.app.strategy;

import com.github.chenzm77.order.types.common.Constants;
import org.springframework.stereotype.Component;

/** 普通订单没有拼团资源步骤。 */
@Component
public class NormalOrderCreationStrategy implements OrderCreationStrategy {

    @Override
    public String orderType() {
        return Constants.OrderType.NORMAL;
    }
}
