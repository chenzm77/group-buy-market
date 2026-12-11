package com.github.chenzm77.fulfillment.app.integration.outbound.event;

import lombok.*;
import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FulfillmentReceivedEvent implements Serializable {
    private Long orderId;
    private long receivedAt;
}
