package com.github.chenzm77.refund.app.integration.outbound.command;

import lombok.*;
import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CancelFulfillmentCommand implements Serializable {
    private Long orderId;
    private Long userId;
    private String refundNo;
    private long refundVersion;
}
