package com.github.chenzm77.inventory.infrastructure.dao.po;

import lombok.Data;

@Data
public class InventoryDeductionPO {
    private Long id;
    private String requestId;
    private Long orderId;
    private Long skuId;
    private Long activityId;
    private Integer quantity;
    private String status;
    private Long createTime;
    private Long updateTime;
}
