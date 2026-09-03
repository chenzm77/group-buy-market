package com.github.chenzm77.order.app.integration.inbound.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 支付成功事实（消费 payment.event.topic:PaymentSucceeded 的本地模型，Schema 归 payment） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentSucceededEventMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private String paymentNo;
    private Long orderId;
    private Long paidAmount;
    private String channel;
    private Long paidAt;
}
