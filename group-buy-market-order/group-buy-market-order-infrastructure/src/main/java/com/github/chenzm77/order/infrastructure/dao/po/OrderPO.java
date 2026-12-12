package com.github.chenzm77.order.infrastructure.dao.po;

import lombok.Data;

@Data
public class OrderPO {
    private Long id;
    private String orderNo;
    private String requestId;
    private Long userId;
    private String orderType;
    private Long spuId;
    private Long skuId;
    private Long activityId;
    private Long teamId;
    private Long teamMemberId;
    private Integer quantity;
    private Long amount;
    private Long originalAmount;
    private Long activityDiscountAmount;
    private Long couponDiscountAmount;
    private Long payableAmount;
    private String priceRuleVersion;
    private String priceSnapshotJson;
    private Long version;
    private Long addressId;
    private String addressSnapshotJson;
    private String afterSalesStatus;
    private long refundVersion;
    private String systemRefundStatus;
    private String systemRefundNo;
    private long systemRefundVersion;
    private String systemRefundReason;
    private Long userCouponId;
    private Long paymentDeadlineAt; // Unix 毫秒
    private String status;
    private Long createTime;
    private Long updateTime;
}
