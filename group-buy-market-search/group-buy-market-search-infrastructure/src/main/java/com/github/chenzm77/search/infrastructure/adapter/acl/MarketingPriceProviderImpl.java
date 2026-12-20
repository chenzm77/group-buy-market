package com.github.chenzm77.search.infrastructure.adapter.acl;

import java.util.concurrent.CompletableFuture;
import com.github.chenzm77.marketing.api.IMarketingService;
import com.github.chenzm77.marketing.api.dto.CouponPriceResultDTO;
import com.github.chenzm77.marketing.api.dto.SpuPriceContextDTO;
import com.github.chenzm77.search.app.acl.CouponPriceVO;
import com.github.chenzm77.search.app.acl.MarketingPriceProvider;

import org.apache.dubbo.rpc.RpcContext;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public class MarketingPriceProviderImpl implements MarketingPriceProvider {

    private final Supplier<IMarketingService> selectedMarketingService;

    public MarketingPriceProviderImpl(Supplier<IMarketingService> selectedMarketingService) {
        this.selectedMarketingService = selectedMarketingService;
    }

    @Override
    public CompletableFuture<Map<Long, CouponPriceVO>> batchQueryBestPriceAsync(Long userId, List<Long> spuIds,
                                                        Map<Long, Long> normalMinPriceMap,
                                                        Map<Long, Long> groupMinPriceMap) {
        if (spuIds == null || spuIds.isEmpty()) {
            return CompletableFuture.completedFuture(Collections.emptyMap());
        }
        List<SpuPriceContextDTO> contexts = spuIds.stream()
                .map(spuId -> SpuPriceContextDTO.builder()
                        .spuId(spuId)
                        .normalMinPrice(normalMinPriceMap == null ? null : normalMinPriceMap.get(spuId))
                        .groupMinPrice(groupMinPriceMap == null ? null : groupMinPriceMap.get(spuId))
                        .build())
                .collect(Collectors.toList());
        // ES 返回后已切换线程。用入口读取的可信身份选版，调用发出后清理本次 RPC 上下文。
        try {
            RpcContext.getServerAttachment().setAttachment("x-gbm-user-id", String.valueOf(userId));
            IMarketingService marketing = selectedMarketingService.get();
            return RpcContext.getServiceContext().asyncCall(() -> marketing.batchQueryBestCouponPrice(userId, contexts))
                    .thenApply(MarketingPriceProviderImpl::toPrices);
        } finally {
            RpcContext.removeContext();
        }
    }

    private static Map<Long, CouponPriceVO> toPrices(List<CouponPriceResultDTO> results) {
        if (results == null) {
            return Collections.emptyMap();
        }
        Map<Long, CouponPriceVO> map = new HashMap<>();
        for (CouponPriceResultDTO r : results) {
            map.put(r.getSpuId(), CouponPriceVO.builder()
                    .spuId(r.getSpuId()).couponAvailable(r.getCouponAvailable())
                    .userCouponId(r.getUserCouponId()).discountAmount(r.getDiscountAmount())
                    .normalCouponPrice(r.getNormalCouponPrice()).groupCouponPrice(r.getGroupCouponPrice())
                    .build());
        }
        return map;
    }
}
