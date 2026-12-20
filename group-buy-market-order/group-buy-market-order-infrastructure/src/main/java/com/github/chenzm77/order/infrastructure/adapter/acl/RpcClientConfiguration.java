package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.goods.api.IGoodsService;
import com.github.chenzm77.order.app.acl.UserAddressProvider;
import com.github.chenzm77.order.domain.order.model.valueobject.ShippingAddress;
import com.github.chenzm77.user.api.IUserService;
import com.github.chenzm77.groupbuy.api.IGroupBuyService;
import com.github.chenzm77.inventory.api.IInventoryService;
import com.github.chenzm77.marketing.api.IMarketingService;
import com.github.chenzm77.order.app.acl.GoodsProvider;
import com.github.chenzm77.order.app.acl.GroupBuyProvider;
import com.github.chenzm77.order.app.acl.InventoryProvider;
import com.github.chenzm77.order.app.acl.MarketingProvider;
import com.github.chenzm77.order.app.acl.PaymentDecisionProvider;
import com.github.chenzm77.payment.api.IPaymentService;
import com.github.chenzm77.rpc.traffic.ReferenceOptions;
import com.github.chenzm77.rpc.traffic.VersionedDubboReferences;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static com.github.chenzm77.rpc.traffic.ReferenceOptions.SKIP_PROVIDER_CHECK;

@Configuration(proxyBeanMethods = false)
public class RpcClientConfiguration {
    @Bean
    UserAddressProvider userAddressProvider(VersionedDubboReferences references) {
        var userService = references.bind("group-buy-market-user", "1.0.0", IUserService.class, SKIP_PROVIDER_CHECK);
        return (userId, addressId) -> {
            var user = userService.get();
            return DubboAsyncCall.invoke(() -> user.queryUserAddress(userId, addressId),
                    address -> new ShippingAddress(address.getReceiverName(), address.getReceiverPhone(),
                            address.getProvince(), address.getCity(), address.getDistrict(), address.getDetailAddress()));
        };
    }

    private static final ReferenceOptions PARTICIPANT_RPC = SKIP_PROVIDER_CHECK.withTimeoutAndRetries(3000, 1);

    @Bean
    PaymentDecisionProvider paymentDecisionProvider(VersionedDubboReferences references) {
        var selectedPayment = references.bind("group-buy-market-payment", "1.0.0", IPaymentService.class,
                SKIP_PROVIDER_CHECK.withTimeoutAndRetries(9000, 0));
        return (orderId, deadlineAt) -> {
            var result = selectedPayment.get().queryPaymentDecision(orderId, deadlineAt);
            return new PaymentDecisionProvider.Decision(
                    PaymentDecisionProvider.Status.valueOf(result.getStatus().name()),
                    result.getPaymentNo(), result.getPaidAmount(), result.getChannel(), result.getPaidAt());
        };
    }

    @Bean
    GoodsProvider goodsProvider(VersionedDubboReferences references) {
        return new GoodsProviderImpl(references.bind(
                "group-buy-market-goods", "1.0.0", IGoodsService.class, SKIP_PROVIDER_CHECK));
    }

    @Bean
    GroupBuyProvider groupBuyProvider(VersionedDubboReferences references) {
        return new GroupBuyProviderImpl(references.bind(
                "group-buy-market-groupbuy", "1.0.0", IGroupBuyService.class, PARTICIPANT_RPC));
    }

    @Bean
    InventoryProvider inventoryProvider(VersionedDubboReferences references) {
        return new InventoryProviderImpl(references.bind(
                "group-buy-market-inventory", "1.0.0", IInventoryService.class, PARTICIPANT_RPC));
    }

    @Bean
    MarketingProvider marketingProvider(VersionedDubboReferences references) {
        return new MarketingProviderImpl(references.bind(
                "group-buy-market-marketing", "1.0.0", IMarketingService.class, PARTICIPANT_RPC));
    }
}
