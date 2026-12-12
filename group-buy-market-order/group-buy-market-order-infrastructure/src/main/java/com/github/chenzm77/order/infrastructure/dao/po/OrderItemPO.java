package com.github.chenzm77.order.infrastructure.dao.po;

import lombok.Data;

@Data
public class OrderItemPO {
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
}
