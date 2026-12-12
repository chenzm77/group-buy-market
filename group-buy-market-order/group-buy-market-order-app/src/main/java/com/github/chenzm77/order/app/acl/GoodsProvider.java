package com.github.chenzm77.order.app.acl;

import java.util.List;
import java.util.Map;

/** 商品服务防腐层 */
public interface GoodsProvider {

    OrderProduct queryOrderProduct(Long spuId, List<Long> skuIds, Long activityId);

    record OrderProduct(Map<Long, SkuPrice> skuPrices, Integer groupSize) {}

    record SkuPrice(Long skuPrice, Long activityPrice, String spuName, String image, String specDescription) {}
}
