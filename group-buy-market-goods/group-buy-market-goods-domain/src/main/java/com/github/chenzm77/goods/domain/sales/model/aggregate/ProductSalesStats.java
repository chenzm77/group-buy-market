package com.github.chenzm77.goods.domain.sales.model.aggregate;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** SPU 累计售出件数，用于商品详情和搜索展示。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductSalesStats implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long spuId;
    private Long effectiveSaleQuantity;
    private Long version;
    private Long updateTime;
}
