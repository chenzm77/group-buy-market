package com.github.chenzm77.inventory.trigger.mq;

import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.trigger.mq.message.OrderCreationAbortedMessage;
import com.github.chenzm77.inventory.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** 创建失败决策：order.event.topic:OrderCreationAborted -> RESERVED->CREATION_CANCELLED + 释放资源（创建 Cancel） */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.ORDER_EVENT,
        selectorExpression = Constants.MqTag.ORDER_CREATION_ABORTED,
        consumerGroup = "inventory-order-creation-aborted-v1")
public class OrderCreationAbortedConsumer implements RocketMQListener<OrderCreationAbortedMessage> {

    @Resource
    private InventoryApplicationService inventoryApplicationService;

    @Override
    public void onMessage(OrderCreationAbortedMessage message) {
        if (message.getOrderId() == null) {
            throw new IllegalArgumentException("OrderCreationAborted 缺少必填 orderId");
        }
        inventoryApplicationService.cancelOrderCreation(message.getOrderId());
    }
}
