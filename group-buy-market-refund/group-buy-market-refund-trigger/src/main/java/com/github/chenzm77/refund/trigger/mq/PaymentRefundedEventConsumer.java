package com.github.chenzm77.refund.trigger.mq;

import com.github.chenzm77.refund.app.integration.inbound.event.PaymentRefundedEventMessage;
import com.github.chenzm77.refund.app.service.RefundProcessingService;
import com.github.chenzm77.refund.types.common.Constants;
import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@RocketMQMessageListener(topic = Constants.MqTopic.PAYMENT_EVENT,
        selectorExpression = Constants.MqTag.PAYMENT_REFUNDED, consumerGroup = "refund-payment-refunded-v1")
public class PaymentRefundedEventConsumer implements RocketMQListener<PaymentRefundedEventMessage> {
    private final RefundProcessingService applicationService;

    @Override
    public void onMessage(PaymentRefundedEventMessage message) {
        applicationService.handlePaymentRefunded(message);
    }
}
