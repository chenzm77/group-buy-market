package com.github.chenzm77.inventory.domain.orderinventory.model.view;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 单 SKU 库存 + 可选活动额度领域视图。
 * activityId 为 null 或无额度记录时，额度相关字段为 null。
 * Application 层负责转换为 api StockResponseDTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockWithQuotaView implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long skuId;
    private Integer totalStock;
    private Integer availableStock;
    private Integer lockedStock;
    private Integer soldStock;
    private Long activityId;
    private Integer totalQuota;
    private Integer availableQuota;
    private Integer lockedQuota;
    private Integer usedQuota;
}
