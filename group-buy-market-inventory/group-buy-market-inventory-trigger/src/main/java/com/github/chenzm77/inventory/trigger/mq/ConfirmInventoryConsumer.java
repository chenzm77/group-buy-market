package com.github.chenzm77.inventory.trigger.mq;

import com.github.chenzm77.inventory.api.dto.ConfirmInventoryCommandDTO;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.trigger.mq.message.ConfirmInventoryMessage;
import com.github.chenzm77.inventory.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * v2.1：inventory.command.topic:ConfirmInventory（精确 Tag；本地消息模型，不共享 RPC DTO）。
 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.INVENTORY_COMMAND,
        selectorExpression = Constants.MqTag.CONFIRM_INVENTORY,
        consumerGroup = "inventory-confirm-v1")
public class ConfirmInventoryConsumer implements RocketMQListener<ConfirmInventoryMessage> {

    @Resource
    private InventoryApplicationService inventoryApplicationService;

    @Override
    public void onMessage(ConfirmInventoryMessage message) {
        inventoryApplicationService.confirmInventory(ConfirmInventoryCommandDTO.builder()
                .orderId(message.getOrderId()).skuId(message.getSkuId())
                .activityId(message.getActivityId()).quantity(message.getQuantity())
                .build());
    }
}
