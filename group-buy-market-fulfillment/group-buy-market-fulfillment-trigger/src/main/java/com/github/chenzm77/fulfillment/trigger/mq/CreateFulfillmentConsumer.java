package com.github.chenzm77.fulfillment.trigger.mq;

import com.github.chenzm77.fulfillment.api.command.CreateFulfillmentCommand;
import com.github.chenzm77.fulfillment.app.service.FulfillmentApplicationService;
import com.github.chenzm77.fulfillment.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * 创建履约单 MQ 消费者。
 * 消费订单服务发送的 CreateFulfillmentCommand。
 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.FULFILLMENT_COMMAND,
        consumerGroup = "fulfillment-create-consumer")
public class CreateFulfillmentConsumer implements RocketMQListener<CreateFulfillmentCommand> {

    @Resource
    private FulfillmentApplicationService fulfillmentApplicationService;

    @Override
    public void onMessage(CreateFulfillmentCommand command) {
        fulfillmentApplicationService.createFulfillment(command);
    }
}