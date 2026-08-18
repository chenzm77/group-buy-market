package com.github.chenzm77.inventory.trigger.mq;

import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.trigger.mq.message.ReleaseInventoryMessage;
import com.github.chenzm77.inventory.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * v2：inventory.command.topic:ReleaseInventory -> RESERVED/ORDER_CONFIRMED 释放（RELEASED）。
 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.INVENTORY_COMMAND,
        selectorExpression = Constants.MqTag.RELEASE_INVENTORY,
        consumerGroup = "inventory-release-v2")
public class ReleaseInventoryConsumer implements RocketMQListener<ReleaseInventoryMessage> {

    @Resource
    private InventoryApplicationService inventoryApplicationService;

    @Override
    public void onMessage(ReleaseInventoryMessage message) {
        if (message.getOrderId() == null) {
            throw new IllegalArgumentException("ReleaseInventory 缺少必填 orderId");
        }
        inventoryApplicationService.releaseOrderInventory(message.getOrderId(), message.getReason());
    }
}
