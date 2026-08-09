package com.github.chenzm77.goods.domain.product.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 商品详情页每 SKU 的可售库存/活动限额（防腐层返回的 domain VO） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SaleableInventoryVO implements Serializable {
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
