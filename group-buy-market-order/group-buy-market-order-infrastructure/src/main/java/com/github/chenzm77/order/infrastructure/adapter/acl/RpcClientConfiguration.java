package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.goods.api.v1_0_0.IGoodsService;
import com.github.chenzm77.groupbuy.api.v1_0_0.IGroupBuyService;
import com.github.chenzm77.inventory.api.v1_0_0.IInventoryService;
import com.github.chenzm77.marketing.api.v1_0_0.IMarketingService;
import com.github.chenzm77.order.domain.acl.GoodsProvider;
import com.github.chenzm77.order.domain.acl.GroupBuyProvider;
import com.github.chenzm77.order.domain.acl.InventoryProvider;
import com.github.chenzm77.order.domain.acl.MarketingProvider;
import com.github.chenzm77.rpc.traffic.RpcTrafficRouter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.util.List;
import java.util.Map;

/** 每个端口登记其支持的下游契约，业务注入的端口在调用时选版。 */
@Configuration(proxyBeanMethods = false)
public class RpcClientConfiguration {
    @Bean
    @Primary
    GoodsProvider goodsProvider(RpcTrafficRouter router, GoodsProviderImpl v1_0_0) {
        RpcTrafficRouter.Target<GoodsProvider> target = router.bind("group-buy-market-goods",
                IGoodsService.VERSION, Map.of(IGoodsService.VERSION, v1_0_0));
        return (spuId, skuId, activityId) -> target.current().validateProduct(spuId, skuId, activityId);
    }

    @Bean
    @Primary
    GroupBuyProvider groupBuyProvider(RpcTrafficRouter router, GroupBuyProviderImpl v1_0_0) {
        RpcTrafficRouter.Target<GroupBuyProvider> target = router.bind("group-buy-market-groupbuy",
                IGroupBuyService.VERSION, Map.of(IGroupBuyService.VERSION, v1_0_0));
        return (orderId, userId, spuId, activityId, groupAction, targetTeamId, targetCount, expireSeconds) ->
                target.current().tryReserveGroupSeat(orderId, userId, spuId, activityId,
                        groupAction, targetTeamId, targetCount, expireSeconds);
    }

    @Bean
    @Primary
    InventoryProvider inventoryProvider(RpcTrafficRouter router, InventoryProviderImpl v1_0_0) {
        RpcTrafficRouter.Target<InventoryProvider> target = router.bind("group-buy-market-inventory",
                IInventoryService.VERSION, Map.of(IInventoryService.VERSION, v1_0_0));
        return new InventoryProvider() {
            @Override
            public StockInfo queryStock(Long skuId, Long activityId) {
                return target.current().queryStock(skuId, activityId);
            }

            @Override
            public InventoryTryResult tryReserveOrderInventory(
                    Long orderId, Long spuId, Long activityId, List<InventoryItem> items) {
                return target.current().tryReserveOrderInventory(orderId, spuId, activityId, items);
            }
        };
    }

    @Bean
    @Primary
    MarketingProvider marketingProvider(RpcTrafficRouter router, MarketingProviderImpl v1_0_0) {
        RpcTrafficRouter.Target<MarketingProvider> target = router.bind("group-buy-market-marketing",
                IMarketingService.VERSION, Map.of(IMarketingService.VERSION, v1_0_0));
        return new MarketingProvider() {
            @Override
            public Long previewCoupon(Long userId, Long userCouponId, Long spuId, Long baseAmount) {
                return target.current().previewCoupon(userId, userCouponId, spuId, baseAmount);
            }

            @Override
            public CouponTryResult tryReserveOrderCoupon(
                    Long orderId, Long userId, Long userCouponId, Long spuId, Long baseAmount, Long expectedDiscountAmount) {
                return target.current().tryReserveOrderCoupon(orderId, userId, userCouponId, spuId,
                        baseAmount, expectedDiscountAmount);
            }
        };
    }
}
