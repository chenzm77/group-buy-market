package com.github.chenzm77.groupbuy.infrastructure.adapter.acl;

import com.github.chenzm77.groupbuy.app.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.groupbuy.app.acl.OrderPaymentReviewProvider;
import com.github.chenzm77.order.api.IOrderService;
import com.github.chenzm77.rpc.traffic.VersionedDubboReferences;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static com.github.chenzm77.rpc.traffic.ReferenceOptions.DEFAULTS;

@Configuration(proxyBeanMethods = false)
public class RpcClientConfiguration {
    @Bean
    OrderPaymentReviewProvider orderPaymentReviewProvider(VersionedDubboReferences references) {
        var selectedOrder = references.bind("group-buy-market-order", "1.0.0", IOrderService.class,
                DEFAULTS.withTimeoutAndRetries(11_000, 0));
        return (orderId, teamId) -> {
            var review = selectedOrder.get().reconcileGroupMemberPayment(orderId, teamId);
            return new OrderPaymentReviewProvider.Review(
                    OrderPaymentReviewProvider.Status.valueOf(review.getStatus().name()), review.getPaidAt());
        };
    }

    @Bean
    OrderCreationDecisionProvider orderCreationDecisionProvider(VersionedDubboReferences references) {
        return new OrderCreationDecisionProviderImpl(references.bind(
                "group-buy-market-order", "1.0.0", IOrderService.class, DEFAULTS.withTimeoutAndRetries(3000, 2)));
    }
}
