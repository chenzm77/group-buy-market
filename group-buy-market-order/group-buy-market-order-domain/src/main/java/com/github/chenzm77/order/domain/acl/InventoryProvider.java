package com.github.chenzm77.order.domain.acl;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 库存服务防腐层 */
public interface InventoryProvider {

    /** 下单锁库存 */
    Long lockInventory(String requestId, Long skuId, Long activityId, Integer quantity);

    /** 订单创建后回写扣减成功 */
    void markDeductionSuccess(String requestId, Long orderId);

    /** 查询可售库存 */
    StockInfo queryStock(Long skuId, Long activityId);

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    class StockInfo {
        private Integer availableStock;
        private Integer availableQuota;
    }
}
