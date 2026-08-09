package com.github.chenzm77.order.domain.acl;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 库存服务防腐层 */
public interface InventoryProvider {

    /** 下单锁库存 */
    Long lockInventory(String requestId, Long skuId, Long activityId, Integer quantity);

    /** v2.1：预留库存，返回 orderInventoryId */
    Long reserveInventory(String requestId, Long skuId, Long activityId, Integer quantity);

    /** 订单创建后回写扣减成功 */
    void markDeductionSuccess(String requestId, Long orderId);

    /** v2.1：按 requestId 绑定订单 */
    void bindOrderInventory(String requestId, Long orderId);

    /** v2.1：撤销预留 */
    void cancelInventoryReservation(String requestId, String reason);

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
