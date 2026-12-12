package com.github.chenzm77.order.domain.order.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 订单明细（多 SKU；一单一 SPU、多 SKU、同 SKU 合并）。金额单位分。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderItem implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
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
    private Long createTime;
    private Long updateTime;

    /** 订单级总件数 */
    public long totalQuantity() {
        return quantity == null ? 0L : quantity;
    }
}
