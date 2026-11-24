package com.github.chenzm77.search.infrastructure.adapter.acl;

import com.github.chenzm77.goods.api.IGoodsService;
import com.github.chenzm77.marketing.api.IMarketingService;
import com.github.chenzm77.rpc.traffic.VersionedDubboReferences;
import com.github.chenzm77.search.domain.product.acl.GoodsProvider;
import com.github.chenzm77.search.domain.product.acl.MarketingPriceProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static com.github.chenzm77.rpc.traffic.ReferenceOptions.SKIP_PROVIDER_CHECK;

@Configuration(proxyBeanMethods = false)
public class RpcClientConfiguration {
    @Bean
    GoodsProvider goodsProvider(VersionedDubboReferences references) {
        return new GoodsProviderImpl(references.bind(
                "group-buy-market-goods", "1.0.0", IGoodsService.class));
    }

    @Bean
    MarketingPriceProvider marketingPriceProvider(VersionedDubboReferences references) {
        return new MarketingPriceProviderImpl(references.bind(
                "group-buy-market-marketing", "1.0.0", IMarketingService.class, SKIP_PROVIDER_CHECK));
    }
}
