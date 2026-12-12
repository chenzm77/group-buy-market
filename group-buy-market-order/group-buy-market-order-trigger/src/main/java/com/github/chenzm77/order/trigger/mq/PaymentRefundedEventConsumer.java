package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.integration.inbound.event.PaymentRefundedEventMessage;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.types.common.Constants;
import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@RocketMQMessageListener(topic = Constants.MqTopic.PAYMENT_EVENT,
        selectorExpression = Constants.MqTag.PAYMENT_REFUNDED, consumerGroup = "order-payment-refunded-v1")
public class PaymentRefundedEventConsumer implements RocketMQListener<PaymentRefundedEventMessage> {
    private final OrderApplicationService applicationService;

    @Override
    public void onMessage(PaymentRefundedEventMessage message) {
        applicationService.handlePaymentRefunded(message);
    }
}
