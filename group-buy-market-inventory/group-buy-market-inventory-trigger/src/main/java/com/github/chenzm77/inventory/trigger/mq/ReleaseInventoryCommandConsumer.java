package com.github.chenzm77.inventory.trigger.mq;

import com.github.chenzm77.inventory.app.integration.inbound.command.ReleaseInventoryCommandMessage;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.INVENTORY_COMMAND,
        selectorExpression = Constants.MqTag.RELEASE_INVENTORY,
        consumerGroup = "inventory-release-v2")
public class ReleaseInventoryCommandConsumer implements RocketMQListener<ReleaseInventoryCommandMessage> {
    @Resource private InventoryApplicationService inventoryApplicationService;
    @Override public void onMessage(ReleaseInventoryCommandMessage message) {
        if (message.getOrderId() == null) throw new IllegalArgumentException("ReleaseInventory 缺少必填 orderId");
        inventoryApplicationService.releaseOrderInventory(message.getOrderId(), message.getReason());
    }
}