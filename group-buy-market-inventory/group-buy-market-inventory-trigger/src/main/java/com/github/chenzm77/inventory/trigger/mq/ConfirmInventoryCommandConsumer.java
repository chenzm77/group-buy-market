package com.github.chenzm77.inventory.trigger.mq;

import com.github.chenzm77.inventory.app.integration.inbound.command.ConfirmInventoryCommandMessage;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.INVENTORY_COMMAND,
        selectorExpression = Constants.MqTag.CONFIRM_INVENTORY,
        consumerGroup = "inventory-confirm-v2")
public class ConfirmInventoryCommandConsumer implements RocketMQListener<ConfirmInventoryCommandMessage> {
    @Resource private InventoryApplicationService inventoryApplicationService;
    @Override public void onMessage(ConfirmInventoryCommandMessage message) {
        if (message.getOrderId() == null) throw new IllegalArgumentException("ConfirmInventory 缺少必填 orderId");
        inventoryApplicationService.markOrderInventorySold(message.getOrderId());
    }
}