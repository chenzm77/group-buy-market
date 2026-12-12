package com.github.chenzm77.payment.infrastructure.dao.po;

import lombok.Data;

@Data
public class PaymentOrderPO {
    private Long id;
    private Long orderId;
    private String paymentNo;
    private String payForm;
    private String payUrl;
    private String channel;
    private Long amount;
    private String subject;
    private String status;
    private String channelOrderNo;
    private String channelResponse;
    private Long callbackTime;
    private Long paymentDeadlineAt;
    private Long paidAt;
    private Long nextQueryAt;
    private int queryCount;
    private String refundNo;
    private String refundSource;
    private long refundVersion;
    private String refundReason;
    private Long refundedAt;
    private Long nextRefundRetryAt;
    private int refundRetryCount;
    private String refundReviewReason;

    private Long createTime;
    private Long updateTime;
}
