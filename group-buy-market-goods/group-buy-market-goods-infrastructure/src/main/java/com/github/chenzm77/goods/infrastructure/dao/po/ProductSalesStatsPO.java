package com.github.chenzm77.goods.infrastructure.dao.po;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductSalesStatsPO {
    private Long spuId;
    private Long effectiveSaleQuantity;
    private Long refundedQuantity;
    private Long version;
    private Long updateTime;
}
