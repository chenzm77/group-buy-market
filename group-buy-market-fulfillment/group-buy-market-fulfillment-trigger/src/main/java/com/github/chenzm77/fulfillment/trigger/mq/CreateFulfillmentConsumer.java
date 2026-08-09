package com.github.chenzm77.fulfillment.trigger.mq;

import com.github.chenzm77.fulfillment.api.command.CreateFulfillmentCommand;
import com.github.chenzm77.fulfillment.app.service.FulfillmentApplicationService;
import com.github.chenzm77.fulfillment.trigger.mq.message.CreateFulfillmentMessage;
import com.github.chenzm77.fulfillment.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * v2.1：fulfillment.command.topic:CreateFulfillment（精确 Tag；本地消息模型，不共享 RPC Command/DTO）。
 * 消费订单服务发送的创建履约命令。
 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.FULFILLMENT_COMMAND,
        selectorExpression = Constants.MqTag.CREATE_FULFILLMENT,
        consumerGroup = "fulfillment-create-v1")
public class CreateFulfillmentConsumer implements RocketMQListener<CreateFulfillmentMessage> {

    @Resource
    private FulfillmentApplicationService fulfillmentApplicationService;

    @Override
    public void onMessage(CreateFulfillmentMessage message) {
        fulfillmentApplicationService.createFulfillment(new CreateFulfillmentCommand(message.getOrderId()));
    }
}
