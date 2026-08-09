package com.github.chenzm77.fulfillment.trigger.mq;

import com.github.chenzm77.fulfillment.api.command.ReceiveFulfillmentCommand;
import com.github.chenzm77.fulfillment.app.service.FulfillmentApplicationService;
import com.github.chenzm77.fulfillment.trigger.mq.message.ReceiveFulfillmentMessage;
import com.github.chenzm77.fulfillment.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * v2.1：fulfillment.command.topic:ReceiveFulfillment（精确 Tag；本地消息模型，不共享 RPC Command/DTO）。
 * 消费订单服务发送的确认收货命令。
 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.FULFILLMENT_COMMAND,
        selectorExpression = Constants.MqTag.RECEIVE_FULFILLMENT,
        consumerGroup = "fulfillment-receive-v1")
public class ReceiveFulfillmentConsumer implements RocketMQListener<ReceiveFulfillmentMessage> {

    @Resource
    private FulfillmentApplicationService fulfillmentApplicationService;

    @Override
    public void onMessage(ReceiveFulfillmentMessage message) {
        fulfillmentApplicationService.receiveFulfillment(new ReceiveFulfillmentCommand(message.getOrderId()));
    }
}
