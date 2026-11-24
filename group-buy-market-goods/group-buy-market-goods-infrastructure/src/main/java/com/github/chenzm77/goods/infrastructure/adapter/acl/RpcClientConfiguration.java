package com.github.chenzm77.goods.infrastructure.adapter.acl;

import com.github.chenzm77.goods.domain.acl.GroupBuyActivityStatsProvider;
import com.github.chenzm77.goods.domain.acl.InventoryStockProvider;
import com.github.chenzm77.goods.domain.acl.MarketingCouponProvider;
import com.github.chenzm77.groupbuy.api.IGroupBuyService;
import com.github.chenzm77.inventory.api.IInventoryService;
import com.github.chenzm77.marketing.api.IMarketingService;
import com.github.chenzm77.rpc.traffic.VersionedDubboReferences;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static com.github.chenzm77.rpc.traffic.ReferenceOptions.SKIP_PROVIDER_CHECK;

@Configuration(proxyBeanMethods = false)
public class RpcClientConfiguration {
    @Bean
    GroupBuyActivityStatsProvider groupBuyActivityStatsProvider(VersionedDubboReferences references) {
        return new GroupBuyActivityStatsProviderImpl(references.bind(
                "group-buy-market-groupbuy", "1.0.0", IGroupBuyService.class, SKIP_PROVIDER_CHECK));
    }

    @Bean
    InventoryStockProvider inventoryStockProvider(VersionedDubboReferences references) {
        return new InventoryStockProviderImpl(references.bind(
                "group-buy-market-inventory", "1.0.0", IInventoryService.class, SKIP_PROVIDER_CHECK));
    }

    @Bean
    MarketingCouponProvider marketingCouponProvider(VersionedDubboReferences references) {
        return new MarketingCouponProviderImpl(references.bind(
                "group-buy-market-marketing", "1.0.0", IMarketingService.class, SKIP_PROVIDER_CHECK.withTimeoutAndRetries(1000, 0)));
    }
}
