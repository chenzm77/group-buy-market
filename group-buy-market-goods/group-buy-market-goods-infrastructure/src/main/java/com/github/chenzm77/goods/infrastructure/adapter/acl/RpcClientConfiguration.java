package com.github.chenzm77.goods.infrastructure.adapter.acl;

import com.github.chenzm77.goods.domain.acl.GroupBuyActivityStatsProvider;
import com.github.chenzm77.goods.domain.acl.InventoryStockProvider;
import com.github.chenzm77.goods.domain.acl.MarketingCouponProvider;
import com.github.chenzm77.groupbuy.api.v1_0_0.IGroupBuyService;
import com.github.chenzm77.inventory.api.v1_0_0.IInventoryService;
import com.github.chenzm77.marketing.api.v1_0_0.IMarketingService;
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
    GroupBuyActivityStatsProvider groupBuyActivityStatsProvider(RpcTrafficRouter router,
                                                        GroupBuyActivityStatsProviderImpl v1_0_0) {
        RpcTrafficRouter.Target<GroupBuyActivityStatsProvider> target = router.bind("group-buy-market-groupbuy",
                IGroupBuyService.VERSION, Map.of(IGroupBuyService.VERSION, v1_0_0));
        return activityId -> target.current().queryShopDetailAsync(activityId);
    }

    @Bean
    @Primary
    InventoryStockProvider inventoryStockProvider(RpcTrafficRouter router, InventoryStockProviderImpl v1_0_0) {
        RpcTrafficRouter.Target<InventoryStockProvider> target = router.bind("group-buy-market-inventory",
                IInventoryService.VERSION, Map.of(IInventoryService.VERSION, v1_0_0));
        return (skuIds, activityId) -> target.current().batchQuerySaleableInventoryAsync(skuIds, activityId);
    }

    @Bean
    @Primary
    MarketingCouponProvider marketingCouponProvider(RpcTrafficRouter router, MarketingCouponProviderImpl v1_0_0) {
        RpcTrafficRouter.Target<MarketingCouponProvider> target = router.bind("group-buy-market-marketing",
                IMarketingService.VERSION, Map.of(IMarketingService.VERSION, v1_0_0));
        return (userId, spuId) -> target.current().queryAvailableCouponsAsync(userId, spuId);
    }
}
