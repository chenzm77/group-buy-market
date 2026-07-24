package com.github.chenzm77.payment.domain.event;

import com.github.chenzm77.payment.types.event.BaseEvent;
import lombok.Getter;

@Getter
public class PaymentSuccessEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;

    private final Long orderId;
    private final String paymentNo;

    public PaymentSuccessEvent(Long orderId, String paymentNo) {
        this.orderId = orderId;
        this.paymentNo = paymentNo;
    }
}
