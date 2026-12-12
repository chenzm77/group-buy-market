package com.github.chenzm77.payment.app.integration.outbound.event;

import lombok.*;
import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PaymentRefundFailedEvent implements Serializable {
    private Long orderId;
    private String refundNo;
    private String refundSource;
    private Long refundAmount;
    private long refundVersion;
    private String failureCode;
    private long occurredAt;
}
