package com.github.chenzm77.order.api.dto;

import java.io.Serializable;
import lombok.*;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SystemRefundDTO implements Serializable {
    private Long orderId;
    private Long userId;
    private Long refundAmount;
    private String refundNo;
    private long refundVersion;
    private String reason;
    private Long updateTime;
}
