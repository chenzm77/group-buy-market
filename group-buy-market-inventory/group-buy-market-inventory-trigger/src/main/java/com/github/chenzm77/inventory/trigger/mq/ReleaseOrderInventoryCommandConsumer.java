package com.github.chenzm77.inventory.trigger.mq;

import com.github.chenzm77.inventory.app.integration.inbound.command.ReleaseOrderInventoryCommandMessage;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.types.common.Constants;
import jakarta.annotation.Resource;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.INVENTORY_COMMAND,
        selectorExpression = Constants.MqTag.RELEASE_ORDER_INVENTORY,
        consumerGroup = "inventory-release-v1")
public class ReleaseOrderInventoryCommandConsumer implements RocketMQListener<ReleaseOrderInventoryCommandMessage> {
    @Resource private InventoryApplicationService inventoryApplicationService;
    @Override public void onMessage(ReleaseOrderInventoryCommandMessage message) {
        if (message.getOrderId() == null) throw new IllegalArgumentException("ReleaseOrderInventory 缺少必填 orderId");
        inventoryApplicationService.releaseOrderInventory(message);
    }
}