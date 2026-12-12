package com.github.chenzm77.refund.app.integration.inbound.event;

import lombok.*;
import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PaymentRefundFailedEventMessage implements Serializable {
    private Long orderId;
    private String refundNo;
    private String refundSource;
    private Long refundAmount;
    private long refundVersion;
    private String failureCode;
    private Long occurredAt;
}
