package com.github.chenzm77.fulfillment.trigger.mq;

import com.github.chenzm77.fulfillment.app.integration.inbound.command.CancelFulfillmentCommandMessage;
import com.github.chenzm77.fulfillment.app.service.FulfillmentApplicationService;
import com.github.chenzm77.fulfillment.types.common.Constants;
import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@RocketMQMessageListener(topic = Constants.MqTopic.FULFILLMENT_COMMAND,
        selectorExpression = Constants.MqTag.CANCEL_FULFILLMENT, consumerGroup = "fulfillment-cancel-v1")
public class CancelFulfillmentCommandConsumer implements RocketMQListener<CancelFulfillmentCommandMessage> {
    private final FulfillmentApplicationService applicationService;

    @Override
    public void onMessage(CancelFulfillmentCommandMessage message) {
        applicationService.cancelFulfillment(message);
    }
}
