package com.github.chenzm77.order.app.strategy;

import com.github.chenzm77.order.api.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.domain.acl.GroupBuyProvider.OccupyResult;
import com.github.chenzm77.order.domain.pricing.PriceQuote;

/** 普通订单与拼团订单在下单流程中的差异。 */
public interface OrderCreationStrategy {

    String orderType();

    default void validate(CreateOrderCommandDTO request, PriceQuote quote) {
    }

    default OccupyResult reserveGroup(CreateOrderCommandDTO request, Long userId, PriceQuote quote) {
        return null;
    }

    default void bindGroup(String requestId, Long orderId) {
    }

    default void compensateGroup(String requestId, String reason) {
    }
}
