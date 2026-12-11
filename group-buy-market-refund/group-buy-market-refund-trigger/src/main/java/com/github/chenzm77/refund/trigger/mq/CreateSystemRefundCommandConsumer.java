package com.github.chenzm77.refund.trigger.mq;

import com.github.chenzm77.refund.app.integration.inbound.command.CreateSystemRefundCommandMessage;
import com.github.chenzm77.refund.app.service.RefundProcessingService;
import com.github.chenzm77.refund.types.common.Constants;
import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@RocketMQMessageListener(topic = Constants.MqTopic.REFUND_COMMAND,
        selectorExpression = Constants.MqTag.CREATE_SYSTEM_REFUND, consumerGroup = "refund-create-system-v1")
public class CreateSystemRefundCommandConsumer implements RocketMQListener<CreateSystemRefundCommandMessage> {
    private final RefundProcessingService applicationService;

    @Override
    public void onMessage(CreateSystemRefundCommandMessage message) {
        applicationService.handleCreateSystemRefund(message);
    }
}
