package com.github.chenzm77.inventory.trigger.mq;

import com.github.chenzm77.inventory.api.dto.ReleaseInventoryCommandDTO;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.trigger.mq.message.ReleaseInventoryMessage;
import com.github.chenzm77.inventory.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * v2.1：inventory.command.topic:ReleaseInventory（精确 Tag；本地消息模型，不共享 RPC DTO）。
 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.INVENTORY_COMMAND,
        selectorExpression = Constants.MqTag.RELEASE_INVENTORY,
        consumerGroup = "inventory-release-v1")
public class ReleaseInventoryConsumer implements RocketMQListener<ReleaseInventoryMessage> {

    @Resource
    private InventoryApplicationService inventoryApplicationService;

    @Override
    public void onMessage(ReleaseInventoryMessage message) {
        inventoryApplicationService.releaseInventory(ReleaseInventoryCommandDTO.builder()
                .orderId(message.getOrderId()).skuId(message.getSkuId())
                .activityId(message.getActivityId()).quantity(message.getQuantity())
                .reason(message.getReason())
                .build());
    }
}
