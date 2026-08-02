package com.github.chenzm77.payment.api.event;

import com.github.chenzm77.payment.types.event.BaseEvent;
import lombok.Getter;

/**
 * 支付成功事件（MQ Event）。
 * 支付服务确认支付成功后发布，由订单/库存等服务消费。
 * 定义方：payment 服务。消费者依赖 payment-api。
 */
@Getter
public class PaymentSuccessEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;

    private final Long orderId;
    private final String paymentNo;

    public PaymentSuccessEvent(Long orderId, String paymentNo) {
        super();
        this.orderId = orderId;
        this.paymentNo = paymentNo;
    }
}
