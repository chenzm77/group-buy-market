package com.github.chenzm77.refund.api.dto;

import lombok.*;
import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RefundDTO implements Serializable {
    private Long id;
    private String refundNo;
    private Long orderId;
    private Long userId;
    private String reason;
    private String refundType;
    private Long inspectionTime;
    private Long inspectionUserId;
    private Boolean restock;
    private long version;
    private String status;
    private Long approveUserId;
    private Long approveTime;
    private String rejectReason;
    private String failReason;
    private Long refundAmount;
    private Long refundTime;
    private String returnLogisticsCompany;
    private String returnLogisticsNo;
    private Long returnShipTime;
    private Long createTime;
    private Long updateTime;
}
