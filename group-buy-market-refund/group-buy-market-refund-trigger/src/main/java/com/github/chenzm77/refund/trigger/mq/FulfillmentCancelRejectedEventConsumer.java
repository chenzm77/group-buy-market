package com.github.chenzm77.refund.trigger.mq;

import com.github.chenzm77.refund.app.integration.inbound.event.FulfillmentCancellationResultMessage;
import com.github.chenzm77.refund.app.service.RefundProcessingService;
import com.github.chenzm77.refund.types.common.Constants;
import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@RocketMQMessageListener(topic = Constants.MqTopic.FULFILLMENT_EVENT,
        selectorExpression = Constants.MqTag.FULFILLMENT_CANCEL_REJECTED, consumerGroup = "refund-fulfillment-cancel-rejected-v1")
public class FulfillmentCancelRejectedEventConsumer implements RocketMQListener<FulfillmentCancellationResultMessage> {
    private final RefundProcessingService applicationService;

    @Override
    public void onMessage(FulfillmentCancellationResultMessage message) {
        applicationService.handleCancellationResult(message, false);
    }
}
