package com.github.chenzm77.fulfillment.app.integration.inbound.command;

import lombok.*;
import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CancelFulfillmentCommandMessage implements Serializable {
    private Long orderId;
    private Long userId;
    private String refundNo;
    private long refundVersion;
}
