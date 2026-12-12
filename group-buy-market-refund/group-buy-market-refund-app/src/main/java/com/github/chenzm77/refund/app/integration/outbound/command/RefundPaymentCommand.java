package com.github.chenzm77.refund.app.integration.outbound.command;

import lombok.*;
import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RefundPaymentCommand implements Serializable {
    private String refundNo;
    private String refundSource;
    private Long orderId;
    private Long refundAmount;
    private String refundReason;
    private long refundVersion;
    private long requestedAt;
}
