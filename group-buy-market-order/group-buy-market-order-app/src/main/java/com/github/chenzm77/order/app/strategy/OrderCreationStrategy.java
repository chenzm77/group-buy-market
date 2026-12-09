package com.github.chenzm77.order.app.strategy;

import com.github.chenzm77.order.app.process.model.NormalizedOrderRequest;
import com.github.chenzm77.order.app.acl.GroupBuyProvider.GroupTryResult;
import com.github.chenzm77.order.domain.order.model.valueobject.PriceQuote;

/** 普通订单与拼团订单在下单流程中的差异。 */
public interface OrderCreationStrategy {

    String orderType();

    default void validate(NormalizedOrderRequest request, PriceQuote quote) {
    }

    /** TCC Try：按 orderId 占团位（一单一个 TeamMember/一个团位）；普通订单返回 null */
    default GroupTryResult tryReserveGroup(Long orderId, NormalizedOrderRequest request, PriceQuote quote) {
        return null;
    }
}
