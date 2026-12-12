package com.github.chenzm77.payment.app.integration.outbound.event;

import lombok.Getter;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/** 支付退款成功事件（MQ Event）。 */
@Getter
public class PaymentRefundedEvent implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String eventId;
    private final String refundNo;
    private final String refundSource;
    private final Long orderId;
    private final String paymentNo;
    private final Long occurredAt;
    private final Long refundAmount;
    private final Long refundedAt;

    public PaymentRefundedEvent(String refundNo, String refundSource, Long orderId, String paymentNo, Long refundAmount, long refundedAt) {
        this.eventId = UUID.randomUUID().toString();
        this.refundNo = refundNo;
        this.refundSource = refundSource;
        this.orderId = orderId;
        this.paymentNo = paymentNo;
        this.refundAmount = refundAmount;
        this.refundedAt = refundedAt;
        this.occurredAt = Instant.now().toEpochMilli();
    }
}