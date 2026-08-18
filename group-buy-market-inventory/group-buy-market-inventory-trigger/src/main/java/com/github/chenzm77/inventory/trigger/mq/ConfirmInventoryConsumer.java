package com.github.chenzm77.inventory.trigger.mq;

import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.trigger.mq.message.ConfirmInventoryMessage;
import com.github.chenzm77.inventory.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * v2：inventory.command.topic:ConfirmInventory -> RESERVED/ORDER_CONFIRMED 卖出（SOLD）。
 * 幂等由订单库存状态机决定；缺 orderId 抛异常，不静默 ACK。
 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.INVENTORY_COMMAND,
        selectorExpression = Constants.MqTag.CONFIRM_INVENTORY,
        consumerGroup = "inventory-confirm-v2")
public class ConfirmInventoryConsumer implements RocketMQListener<ConfirmInventoryMessage> {

    @Resource
    private InventoryApplicationService inventoryApplicationService;

    @Override
    public void onMessage(ConfirmInventoryMessage message) {
        if (message.getOrderId() == null) {
            throw new IllegalArgumentException("ConfirmInventory 缺少必填 orderId");
        }
        inventoryApplicationService.markOrderInventorySold(message.getOrderId());
    }
}
