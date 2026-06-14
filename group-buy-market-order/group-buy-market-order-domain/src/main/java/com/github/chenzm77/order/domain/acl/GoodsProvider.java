package com.github.chenzm77.order.domain.acl;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商品服务防腐层 */
public interface GoodsProvider {

    /** 校验商品/SKU 是否可售卖，返回校验信息 */
    ProductInfo validateProduct(Long spuId, Long skuId, Long activityId);

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    class ProductInfo {
        private Long spuId;
        private Long skuId;
        private Long price;
        private Boolean saleable;
    }
}
