package com.github.chenzm77.fulfillment.trigger.mq;

import com.github.chenzm77.fulfillment.api.command.ReceiveFulfillmentCommand;
import com.github.chenzm77.fulfillment.app.service.FulfillmentApplicationService;
import com.github.chenzm77.fulfillment.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * 确认收货 MQ 消费者。
 * 消费订单服务发送的 ReceiveFulfillmentCommand。
 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.FULFILLMENT_COMMAND,
        consumerGroup = "fulfillment-receive-consumer")
public class ReceiveFulfillmentConsumer implements RocketMQListener<ReceiveFulfillmentCommand> {

    @Resource
    private FulfillmentApplicationService fulfillmentApplicationService;

    @Override
    public void onMessage(ReceiveFulfillmentCommand command) {
        fulfillmentApplicationService.receiveFulfillment(command);
    }
}