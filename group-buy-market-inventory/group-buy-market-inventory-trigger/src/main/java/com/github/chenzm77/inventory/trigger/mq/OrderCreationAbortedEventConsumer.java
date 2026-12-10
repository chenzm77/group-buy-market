package com.github.chenzm77.inventory.trigger.mq;

import com.github.chenzm77.inventory.app.integration.inbound.event.OrderCreationAbortedEventMessage;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.types.common.Constants;
import jakarta.annotation.Resource;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.ORDER_EVENT,
        selectorExpression = Constants.MqTag.ORDER_CREATION_ABORTED,
        consumerGroup = "inventory-order-creation-aborted-v1")
public class OrderCreationAbortedEventConsumer implements RocketMQListener<OrderCreationAbortedEventMessage> {
    @Resource
    private InventoryApplicationService inventoryApplicationService;
    @Override
    public void onMessage(OrderCreationAbortedEventMessage message) {
        if (message.getOrderId() == null)
            throw new IllegalArgumentException("OrderCreationAborted 缺少必填 orderId");
        inventoryApplicationService.cancelOrderCreation(message);
    }
}