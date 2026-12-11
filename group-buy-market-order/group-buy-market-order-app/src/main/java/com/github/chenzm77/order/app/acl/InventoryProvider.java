package com.github.chenzm77.order.app.acl;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** 库存服务防腐层 */
public interface InventoryProvider {

    /** 查询可售库存 */
    StockInfo queryStock(Long skuId, Long activityId);

    /** TCC Try：按 orderId 原子预留多 SKU 库存；成功响应丢失后重试返回原结果 */
    CompletableFuture<InventoryTryResult> tryReserveOrderInventoryAsync(
            Long orderId, Long spuId, Long activityId, List<InventoryItem> items);

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    class InventoryItem {
        private Long skuId;
        private Integer quantity;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    class InventoryTryResult {
        private Long orderId;
        private String status;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    class StockInfo {
        private Integer availableStock;
        private Integer availableQuota;
    }
}
