package com.github.chenzm77.inventory.trigger.mq;

import com.github.chenzm77.inventory.app.integration.inbound.event.OrderCreationCommittedEventMessage;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.ORDER_EVENT,
        selectorExpression = Constants.MqTag.ORDER_CREATION_COMMITTED,
        consumerGroup = "inventory-order-creation-committed-v1")
public class OrderCreationCommittedEventConsumer implements RocketMQListener<OrderCreationCommittedEventMessage> {
    @Resource private InventoryApplicationService inventoryApplicationService;
    @Override public void onMessage(OrderCreationCommittedEventMessage message) {
        if (message.getOrderId() == null) throw new IllegalArgumentException("OrderCreationCommitted 缺少必填 orderId");
        inventoryApplicationService.confirmOrderCreation(message.getOrderId());
    }
}