package com.github.chenzm77.refund.infrastructure.dao.po;

import lombok.Data;

@Data
public class RefundOrderPO {
    private Long id;
    private String refundNo;
    private Long orderId;
    private Long userId;
    private String reason;
    private String status;
    private Long approveUserId;
    private Long approveTime;
    private String rejectReason;
    private String failReason;
    private String returnLogisticsCompany;
    private String returnLogisticsNo;
    private Long returnShipTime;
    private Long refundTime;
    private Long createTime;
    private Long updateTime;
}
