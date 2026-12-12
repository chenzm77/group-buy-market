package com.github.chenzm77.order.domain.order.model.valueobject;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 多 SKU 报价明细。金额 Long、单位分；乘法 Math.multiplyExact，汇总 Math.addExact。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PriceQuoteItem implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long skuId;
    /** 下单报价时冻结的商品展示信息。 */
    private String spuName;
    private String image;
    private String specDescription;
    private Integer quantity;
    private Long originalUnitPrice;
    private Long dealUnitPrice;
    private Long originalSubtotal;
    private Long activityDiscountSubtotal;
    private Long dealSubtotal;
}
