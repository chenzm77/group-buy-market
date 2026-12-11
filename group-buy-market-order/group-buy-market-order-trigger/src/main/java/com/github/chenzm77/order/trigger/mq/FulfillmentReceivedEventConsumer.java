package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.integration.inbound.event.FulfillmentReceivedEventMessage;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.types.common.Constants;
import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@RocketMQMessageListener(topic = Constants.MqTopic.FULFILLMENT_EVENT,
        selectorExpression = Constants.MqTag.FULFILLMENT_RECEIVED, consumerGroup = "order-fulfillment-received-v1")
public class FulfillmentReceivedEventConsumer implements RocketMQListener<FulfillmentReceivedEventMessage> {
    private final OrderApplicationService applicationService;

    @Override
    public void onMessage(FulfillmentReceivedEventMessage message) {
        applicationService.markReceived(message.getOrderId());
    }
}
