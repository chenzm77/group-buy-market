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
    private String status;
    private Long approveUserId;
    private Long approveTime;
    private String rejectReason;
    private String failReason;
    private Long createTime;
    private Long updateTime;
}
