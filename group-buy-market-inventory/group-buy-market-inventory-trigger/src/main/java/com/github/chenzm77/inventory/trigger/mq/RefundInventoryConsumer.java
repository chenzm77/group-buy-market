package com.github.chenzm77.inventory.trigger.mq;

import com.github.chenzm77.inventory.api.dto.RefundInventoryCommandDTO;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.trigger.mq.message.RefundInventoryMessage;
import com.github.chenzm77.inventory.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * v2.1：inventory.command.topic:RefundInventory（精确 Tag；本地消息模型，不共享 RPC DTO）。
 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.INVENTORY_COMMAND,
        selectorExpression = Constants.MqTag.REFUND_INVENTORY,
        consumerGroup = "inventory-refund-v1")
public class RefundInventoryConsumer implements RocketMQListener<RefundInventoryMessage> {

    @Resource
    private InventoryApplicationService inventoryApplicationService;

    @Override
    public void onMessage(RefundInventoryMessage message) {
        inventoryApplicationService.refundInventory(RefundInventoryCommandDTO.builder()
                .refundId(message.getRefundId()).orderId(message.getOrderId())
                .skuId(message.getSkuId()).activityId(message.getActivityId())
                .quantity(message.getQuantity())
                .build());
    }
}
