package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.integration.inbound.event.RefundProgressEventMessage;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.types.common.Constants;
import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@RocketMQMessageListener(topic = Constants.MqTopic.REFUND_EVENT,
        selectorExpression = Constants.MqTag.REFUND_PROCESSING, consumerGroup = "order-refund-processing-v1")
public class RefundProcessingEventConsumer implements RocketMQListener<RefundProgressEventMessage> {
    private final OrderApplicationService applicationService;

    @Override
    public void onMessage(RefundProgressEventMessage message) {
        applicationService.handleRefundProgress(message, "REFUNDING");
    }
}
