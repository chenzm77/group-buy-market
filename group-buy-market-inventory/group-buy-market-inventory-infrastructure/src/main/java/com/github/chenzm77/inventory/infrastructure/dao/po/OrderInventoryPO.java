package com.github.chenzm77.inventory.infrastructure.dao.po;

import lombok.Data;

@Data
public class OrderInventoryPO {
    private Long id;
    private String requestId;
    private Long orderId;
    private Long spuId;
    private Long skuId;
    private Long activityId;
    private Integer quantity;
    private String resourceFingerprint;
    private String status;
    private String cancelReason;
    private String refundId;
    private Long version;
    private Long createTime;
    private Long updateTime;
}
