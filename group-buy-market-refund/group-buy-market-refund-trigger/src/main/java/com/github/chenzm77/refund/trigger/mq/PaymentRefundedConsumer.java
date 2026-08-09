package com.github.chenzm77.refund.trigger.mq;

import com.github.chenzm77.refund.app.service.RefundApplicationService;
import com.github.chenzm77.refund.trigger.mq.message.PaymentRefundedMessage;
import com.github.chenzm77.refund.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** 支付退款成功：payment.event.topic:PaymentRefunded → REFUNDING→SUCCESS */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.PAYMENT_EVENT,
        selectorExpression = Constants.MqTag.PAYMENT_REFUNDED,
        consumerGroup = "refund-payment-refunded-v1")
public class PaymentRefundedConsumer implements RocketMQListener<PaymentRefundedMessage> {

    @Resource
    private RefundApplicationService refundApplicationService;

    @Override
    public void onMessage(PaymentRefundedMessage message) {
        if (message.getRefundNo() != null) {
            refundApplicationService.handlePaymentRefunded(message.getRefundNo());
        }
    }
}
