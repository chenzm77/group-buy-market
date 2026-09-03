package com.github.chenzm77.payment.app.integration.outbound.event;

import com.github.chenzm77.payment.types.event.BaseEvent;
import lombok.Getter;

/** 支付成功事件（MQ Event）。 */
@Getter
public class PaymentSucceededEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;

    private final Long orderId;
    private final String paymentNo;

    public PaymentSucceededEvent(Long orderId, String paymentNo) {
        super();
        this.orderId = orderId;
        this.paymentNo = paymentNo;
    }
}