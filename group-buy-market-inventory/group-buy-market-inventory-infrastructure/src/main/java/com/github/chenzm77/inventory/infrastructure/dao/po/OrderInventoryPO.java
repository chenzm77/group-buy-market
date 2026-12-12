package com.github.chenzm77.inventory.infrastructure.dao.po;

import lombok.Data;

@Data
public class OrderInventoryPO {
    private Long orderId;
    private Long spuId;
    private Long activityId;
    private String resourceFingerprint;
    private String status;
    private String cancelReason;
    private String refundNo;
    private Long version;
    private Long createTime;
    private Long updateTime;
}
