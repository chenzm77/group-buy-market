package com.github.chenzm77.inventory.trigger.mq;

import com.github.chenzm77.inventory.app.integration.inbound.command.ReverseOrderInventoryCommandMessage;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.types.common.Constants;
import jakarta.annotation.Resource;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.INVENTORY_COMMAND,
        selectorExpression = Constants.MqTag.REVERSE_ORDER_INVENTORY,
        consumerGroup = "inventory-reverse-v1")
public class ReverseOrderInventoryCommandConsumer implements RocketMQListener<ReverseOrderInventoryCommandMessage> {
    @Resource private InventoryApplicationService inventoryApplicationService;
    @Override public void onMessage(ReverseOrderInventoryCommandMessage message) {
        if (message.getOrderId() == null || message.getRefundNo() == null)
            throw new IllegalArgumentException("ReverseOrderInventory 缺少必填 orderId/refundNo");
        inventoryApplicationService.reverseOrderInventory(message);
    }
}