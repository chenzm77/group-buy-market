package com.github.chenzm77.inventory.domain.orderinventory.model.view;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 批量可售库存/活动限额领域视图（商品详情页使用）。
 * 同时表达 Stock 与 ActivityQuota 两套字段集；Application 层负责转换为 api DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SaleableInventoryView implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long skuId;
    private Integer availableStock;
    private Integer lockedStock;
    private Integer soldStock;
    private Long activityId;
    private Integer availableQuota;
    private Integer lockedQuota;
    private Integer usedQuota;
}
