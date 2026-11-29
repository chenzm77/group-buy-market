package com.github.chenzm77.goods.app.acl;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 商品详情需要的 SKU 库存和活动额度。 */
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
