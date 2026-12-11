package com.github.chenzm77.order.infrastructure.dao.po;

import lombok.Data;

@Data
public class OrderCreationProcessPO {
    private String requestId;
    private Long orderId;
    private Long userId;
    private String orderType;
    private Long userCouponId;
    private String groupAction;
    private Long targetTeamId;
    private String requestFingerprint;
    private String requestSnapshotJson;
    private String priceSnapshotJson;
    private String addressSnapshotJson;
    private Long payableAmount;
    private Long quoteExpireAt;
    private String status;
    private String ownerToken;
    private Long leaseUntil;
    private Long decisionDeadline;
    private Long lastProgressAt;
    private String failureCode;
    private String failureReason;
    private String lastTechnicalError;
    private Integer retryCount;
    private Long version;
    private Long createTime;
    private Long updateTime;
}
