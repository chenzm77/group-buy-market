package com.github.chenzm77.refund.app.integration.inbound.event;

import lombok.*;
import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FulfillmentCancellationResultMessage implements Serializable {
    private Long orderId;
    private String refundNo;
    private long refundVersion;
    private String fulfillmentStatus;
    private Long occurredAt;
}
