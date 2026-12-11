package com.github.chenzm77.order.app.integration.inbound.event;

import lombok.*;
import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FulfillmentReceivedEventMessage implements Serializable {
    private Long orderId;
    private long receivedAt;
}
