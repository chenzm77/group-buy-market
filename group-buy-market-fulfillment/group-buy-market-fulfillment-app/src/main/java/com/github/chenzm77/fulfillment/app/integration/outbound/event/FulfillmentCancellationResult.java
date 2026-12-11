package com.github.chenzm77.fulfillment.app.integration.outbound.event;

import lombok.*;
import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FulfillmentCancellationResult implements Serializable {
    private Long orderId;
    private String refundNo;
    private long refundVersion;
    private String fulfillmentStatus;
    private long occurredAt;
}
