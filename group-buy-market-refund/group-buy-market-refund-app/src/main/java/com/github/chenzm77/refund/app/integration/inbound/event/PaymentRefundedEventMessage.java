package com.github.chenzm77.refund.app.integration.inbound.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 支付退款成功事实（消费 payment-event-topic:PaymentRefunded 的本地模型，Schema 归 payment） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentRefundedEventMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private String refundNo;
    private String refundSource;
    private Long orderId;
    private String paymentNo;
    private Long refundAmount;
    private Long refundedAt;
    private String eventId;
    private Long occurredAt;
}
