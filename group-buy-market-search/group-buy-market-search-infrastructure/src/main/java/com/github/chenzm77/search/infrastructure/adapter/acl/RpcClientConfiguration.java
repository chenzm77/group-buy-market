package com.github.chenzm77.search.infrastructure.adapter.acl;

import com.github.chenzm77.goods.api.v1_0_0.IGoodsService;
import com.github.chenzm77.marketing.api.v1_0_0.IMarketingService;
import com.github.chenzm77.rpc.traffic.RpcTrafficRouter;
import com.github.chenzm77.search.domain.product.acl.GoodsProvider;
import com.github.chenzm77.search.domain.product.acl.MarketingPriceProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.util.Map;

/** 每个端口登记其支持的下游契约，业务注入的端口在调用时选版。 */
@Configuration(proxyBeanMethods = false)
public class RpcClientConfiguration {
    @Bean
    @Primary
    GoodsProvider goodsProvider(RpcTrafficRouter router, GoodsProviderImpl v1_0_0) {
        RpcTrafficRouter.Target<GoodsProvider> target = router.bind("group-buy-market-goods",
                IGoodsService.VERSION, Map.of(IGoodsService.VERSION, v1_0_0));
        return spuId -> target.current().getProductIndexSnapshot(spuId);
    }

    @Bean
    @Primary
    MarketingPriceProvider marketingPriceProvider(RpcTrafficRouter router, MarketingPriceProviderImpl v1_0_0) {
        RpcTrafficRouter.Target<MarketingPriceProvider> target = router.bind("group-buy-market-marketing",
                IMarketingService.VERSION, Map.of(IMarketingService.VERSION, v1_0_0));
        return (userId, spuIds, normalMinPriceMap, groupMinPriceMap) ->
                target.current().batchQueryBestPrice(userId, spuIds, normalMinPriceMap, groupMinPriceMap);
    }
}
