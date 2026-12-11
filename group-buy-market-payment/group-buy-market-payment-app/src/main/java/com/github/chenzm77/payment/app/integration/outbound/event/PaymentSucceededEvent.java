package com.github.chenzm77.payment.app.integration.outbound.event;

import com.github.chenzm77.payment.types.event.BaseEvent;
import lombok.Getter;

/** 支付成功事件（MQ Event）。 */
@Getter
public class PaymentSucceededEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;

    private final Long orderId;
    private final String paymentNo;

    private final Long paidAmount;
    private final String channel;
    private final long paidAt;

    public PaymentSucceededEvent(Long orderId, String paymentNo, Long paidAmount, String channel, long paidAt) {
        super();
        this.orderId = orderId;
        this.paymentNo = paymentNo;
        this.paidAmount = paidAmount;
        this.channel = channel;
        this.paidAt = paidAt;
    }
}