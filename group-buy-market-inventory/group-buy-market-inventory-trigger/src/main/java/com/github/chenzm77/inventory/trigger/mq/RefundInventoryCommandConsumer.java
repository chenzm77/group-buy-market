package com.github.chenzm77.inventory.trigger.mq;

import com.github.chenzm77.inventory.app.integration.inbound.command.RefundInventoryCommandMessage;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.INVENTORY_COMMAND,
        selectorExpression = Constants.MqTag.REFUND_INVENTORY,
        consumerGroup = "inventory-refund-v2")
public class RefundInventoryCommandConsumer implements RocketMQListener<RefundInventoryCommandMessage> {
    @Resource private InventoryApplicationService inventoryApplicationService;
    @Override public void onMessage(RefundInventoryCommandMessage message) {
        if (message.getOrderId() == null || message.getRefundId() == null)
            throw new IllegalArgumentException("RefundInventory 缺少必填 orderId/refundId");
        inventoryApplicationService.refundOrderInventory(message.getRefundId(), message.getOrderId());
    }
}