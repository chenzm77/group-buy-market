package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.integration.inbound.event.FulfillmentCanceledEventMessage;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.types.common.Constants;
import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@RocketMQMessageListener(topic = Constants.MqTopic.FULFILLMENT_EVENT,
        selectorExpression = Constants.MqTag.FULFILLMENT_CANCELED, consumerGroup = "order-fulfillment-canceled-v1")
public class FulfillmentCanceledEventConsumer implements RocketMQListener<FulfillmentCanceledEventMessage> {
    private final OrderApplicationService applicationService;

    @Override
    public void onMessage(FulfillmentCanceledEventMessage message) {
        applicationService.closeFulfillmentCanceledOrder(message.getOrderId());
    }
}
