package com.github.chenzm77.inventory.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 批量可售库存/活动限额查询结果（商品详情页使用） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SaleableInventoryDTO implements Serializable {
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
