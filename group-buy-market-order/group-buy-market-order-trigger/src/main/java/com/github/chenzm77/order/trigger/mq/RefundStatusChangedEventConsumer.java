package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.integration.inbound.event.RefundStatusChangedEventMessage;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.types.common.Constants;
import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@RocketMQMessageListener(topic = Constants.MqTopic.REFUND_EVENT,
        selectorExpression = Constants.MqTag.REFUND_STATUS_CHANGED, consumerGroup = "order-refund-status-changed-v1")
public class RefundStatusChangedEventConsumer implements RocketMQListener<RefundStatusChangedEventMessage> {
    private final OrderApplicationService applicationService;

    @Override
    public void onMessage(RefundStatusChangedEventMessage message) {
        applicationService.handleRefundStatusChanged(message);
    }
}
