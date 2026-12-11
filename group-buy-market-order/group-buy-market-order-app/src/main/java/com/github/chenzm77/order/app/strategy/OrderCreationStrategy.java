package com.github.chenzm77.order.app.strategy;

import com.github.chenzm77.order.app.process.model.NormalizedOrderRequest;
import com.github.chenzm77.order.app.acl.GroupBuyProvider.GroupTryResult;
import com.github.chenzm77.order.domain.order.model.valueobject.PriceQuote;

import java.util.concurrent.CompletableFuture;

/** 普通订单与拼团订单在下单流程中的差异。 */
public interface OrderCreationStrategy {

    String orderType();

    default void validate(NormalizedOrderRequest request, PriceQuote quote) {
    }

    /** 拼团单按 orderId 占团位，普通单直接完成此步骤。 */
    default CompletableFuture<GroupTryResult> tryReserveGroupAsync(
            Long orderId, NormalizedOrderRequest request, PriceQuote quote) {
        return CompletableFuture.completedFuture(null);
    }
}
