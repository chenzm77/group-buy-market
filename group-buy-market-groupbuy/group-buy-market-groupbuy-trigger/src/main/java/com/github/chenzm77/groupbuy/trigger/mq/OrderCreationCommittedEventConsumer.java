package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.app.integration.inbound.event.OrderCreationCommittedEventMessage;
import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.ORDER_EVENT,
        selectorExpression = Constants.MqTag.ORDER_CREATION_COMMITTED,
        consumerGroup = "groupbuy-order-creation-committed-v1")
public class OrderCreationCommittedEventConsumer implements RocketMQListener<OrderCreationCommittedEventMessage> {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public void onMessage(OrderCreationCommittedEventMessage message) {
        if (message.getOrderId() == null) throw new IllegalArgumentException("OrderCreationCommitted 缺少必填 orderId");
        if (!"GROUP_BUY".equals(message.getOrderType())) return;
        groupBuyApplicationService.confirmOrderCreation(message.getOrderId());
    }
}