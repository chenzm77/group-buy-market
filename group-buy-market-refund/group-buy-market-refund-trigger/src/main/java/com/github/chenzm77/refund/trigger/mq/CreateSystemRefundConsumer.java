package com.github.chenzm77.refund.trigger.mq;

import com.github.chenzm77.refund.app.message.CreateSystemRefundMessage;
import com.github.chenzm77.refund.app.service.RefundApplicationService;
import com.github.chenzm77.refund.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** 系统退款命令：refund.command.topic:CreateSystemRefund（拼团失败等） */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.REFUND_COMMAND,
        selectorExpression = Constants.MqTag.CREATE_SYSTEM_REFUND,
        consumerGroup = "refund-create-system-v1")
public class CreateSystemRefundConsumer implements RocketMQListener<CreateSystemRefundMessage> {

    @Resource
    private RefundApplicationService refundApplicationService;

    @Override
    public void onMessage(CreateSystemRefundMessage message) {
        refundApplicationService.handleCreateSystemRefund(message);
    }
}
