package com.github.chenzm77.inventory.trigger.mq;

import com.github.chenzm77.inventory.app.integration.inbound.command.MarkOrderInventorySoldCommandMessage;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.types.common.Constants;
import jakarta.annotation.Resource;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.INVENTORY_COMMAND,
        selectorExpression = Constants.MqTag.MARK_ORDER_INVENTORY_SOLD,
        consumerGroup = "inventory-mark-sold-v1")
public class MarkOrderInventorySoldCommandConsumer implements RocketMQListener<MarkOrderInventorySoldCommandMessage> {
    @Resource private InventoryApplicationService inventoryApplicationService;
    @Override public void onMessage(MarkOrderInventorySoldCommandMessage message) {
        if (message.getOrderId() == null) throw new IllegalArgumentException("MarkOrderInventorySold 缺少必填 orderId");
        inventoryApplicationService.markOrderInventorySold(message);
    }
}