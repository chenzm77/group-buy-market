package com.github.chenzm77.search.domain.product.acl;

import com.github.chenzm77.search.domain.product.model.vo.CouponPriceVO;

import java.util.List;
import java.util.Map;

/** 营销服务防腐层（搜索个性化补价） */
public interface MarketingPriceProvider {

    /**
     * 一页批量补价：入参 spuId + 公共最低价（normalMinPrice/groupMinPrice），
     * 返回按 spuId 映射的券后价；marketing 不可用时可降级（调用方捕获异常返回公共价）。
     */
    Map<Long, CouponPriceVO> batchQueryBestPrice(Long userId, List<Long> spuIds,
                                                 Map<Long, Long> normalMinPriceMap,
                                                 Map<Long, Long> groupMinPriceMap);
}
