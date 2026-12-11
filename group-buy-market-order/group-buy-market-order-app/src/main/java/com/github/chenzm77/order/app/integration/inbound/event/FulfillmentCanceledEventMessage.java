package com.github.chenzm77.order.app.integration.inbound.event;

import lombok.*;
import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FulfillmentCanceledEventMessage implements Serializable {
    private Long orderId;
    private String refundNo;
    private Long refundVersion;
    private String fulfillmentStatus;
    private Long occurredAt;
}
