package com.github.chenzm77.order.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 订单明细返回对象（多 SKU） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderItemDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long skuId;
    private Integer quantity;
    private Long originalUnitPrice;
    private Long dealUnitPrice;
    private Long originalSubtotal;
    private Long activityDiscountSubtotal;
    private Long dealSubtotal;
}
