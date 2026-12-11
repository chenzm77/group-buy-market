package com.github.chenzm77.refund.trigger.mq;

import com.github.chenzm77.refund.app.integration.inbound.event.PaymentRefundFailedEventMessage;
import com.github.chenzm77.refund.app.service.RefundProcessingService;
import com.github.chenzm77.refund.types.common.Constants;
import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@RocketMQMessageListener(topic = Constants.MqTopic.PAYMENT_EVENT,
        selectorExpression = Constants.MqTag.PAYMENT_REFUND_FAILED, consumerGroup = "refund-payment-refund-failed-v1")
public class PaymentRefundFailedEventConsumer implements RocketMQListener<PaymentRefundFailedEventMessage> {
    private final RefundProcessingService applicationService;

    @Override
    public void onMessage(PaymentRefundFailedEventMessage message) {
        applicationService.handlePaymentRefundFailed(message);
    }
}
