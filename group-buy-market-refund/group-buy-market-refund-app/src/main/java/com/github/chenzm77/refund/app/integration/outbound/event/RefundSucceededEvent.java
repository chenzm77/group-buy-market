package com.github.chenzm77.refund.app.integration.outbound.event;

import lombok.Getter;
import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

@Getter
public class RefundSucceededEvent implements Serializable {
    private final String eventId;
    private final Long refundId;
    private final String refundNo;
    private final Long orderId;
    private final Long userId;
    private final Long occurredAt;

    public RefundSucceededEvent(Long refundId, String refundNo, Long orderId, Long userId) {
        this.eventId = UUID.randomUUID().toString();
        this.refundId = refundId;
        this.refundNo = refundNo;
        this.orderId = orderId;
        this.userId = userId;
        this.occurredAt = Instant.now().getEpochSecond();
    }
}
