package com.github.chenzm77.order.app.integration.inbound.event;

import lombok.*;
import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RefundStatusChangedEventMessage implements Serializable {
    private Long refundId;
    private String refundNo;
    private Long orderId;
    private Long userId;
    private Long refundAmount;
    private String refundType;
    private String refundStatus;
    private long refundVersion;
    private Boolean restock;
    private String reason;
    private Long occurredAt;
}
