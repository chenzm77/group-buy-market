package com.github.chenzm77.search.infrastructure.adapter.acl;

import com.github.chenzm77.marketing.api.IMarketingService;
import com.github.chenzm77.marketing.api.dto.CouponPriceResultDTO;
import com.github.chenzm77.marketing.api.dto.SpuPriceContextDTO;
import com.github.chenzm77.search.domain.product.acl.MarketingPriceProvider;
import com.github.chenzm77.search.domain.product.model.vo.CouponPriceVO;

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
    public Map<Long, CouponPriceVO> batchQueryBestPrice(Long userId, List<Long> spuIds,
                                                        Map<Long, Long> normalMinPriceMap,
                                                        Map<Long, Long> groupMinPriceMap) {
        if (spuIds == null || spuIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<SpuPriceContextDTO> contexts = spuIds.stream()
                .map(spuId -> SpuPriceContextDTO.builder()
                        .spuId(spuId)
                        .normalMinPrice(normalMinPriceMap == null ? null : normalMinPriceMap.get(spuId))
                        .groupMinPrice(groupMinPriceMap == null ? null : groupMinPriceMap.get(spuId))
                        .build())
                .collect(Collectors.toList());
        List<CouponPriceResultDTO> results = selectedMarketingService.get().batchQueryBestCouponPrice(userId, contexts);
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
