package com.github.chenzm77.payment.api.event;

import com.github.chenzm77.payment.types.event.BaseEvent;
import lombok.Getter;

/**
 * 支付成功事件（MQ Event）。
 * 支付服务确认支付成功后发布，由订单等服务消费。
 * 定义方：payment 服务。v2.1：逻辑名统一为 PaymentSucceeded（messageType/Tag 为 PaymentSucceeded）。
 */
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
