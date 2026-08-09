package com.github.chenzm77.order.domain.acl;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商品服务防腐层 */
public interface GoodsProvider {

    ProductInfo validateProduct(Long spuId, Long skuId, Long activityId);

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    class ProductInfo {
        private Long spuId;
        private Long skuId;
        private Long skuPrice;           // SKU 单价
        private Long activityItemPrice;  // 活动价（拼团订单）
        private Boolean spuOnShelf;      // SPU 上架状态
        private Boolean activityValid;   // 活动是否有效（拼团订单）
        private Integer groupSize;       // 活动成团人数 groupSize（开团 targetCount 必须非空）
    }
}
