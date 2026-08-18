package com.github.chenzm77.order.infrastructure.dao.po;

import lombok.Data;

@Data
public class OrderItemPO {
    private Long id;
    private Long orderId;
    private Long skuId;
    private Integer quantity;
    private Long originalUnitPrice;
    private Long dealUnitPrice;
    private Long originalSubtotal;
    private Long activityDiscountSubtotal;
    private Long dealSubtotal;
    private Long createTime;
    private Long updateTime;
}
