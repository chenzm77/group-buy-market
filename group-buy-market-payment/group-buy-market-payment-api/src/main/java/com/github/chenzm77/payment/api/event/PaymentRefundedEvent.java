package com.github.chenzm77.payment.api.event;

import lombok.Getter;
import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/**
 * 支付退款成功事件（MQ Event）。
 * 支付服务完成资金退款后发布。
 * 定义方：payment 服务。
 * 消费方：refund 服务（REFUNDING→SUCCESS）。
 */
@Getter
public class PaymentRefundedEvent implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String eventId;
    private final String refundNo;
    private final Long orderId;
    private final String paymentNo;
    private final Long occurredAt;

    public PaymentRefundedEvent(String refundNo, Long orderId, String paymentNo) {
        this.eventId = UUID.randomUUID().toString();
        this.refundNo = refundNo;
        this.orderId = orderId;
        this.paymentNo = paymentNo;
        this.occurredAt = Instant.now().getEpochSecond();
    }
}
