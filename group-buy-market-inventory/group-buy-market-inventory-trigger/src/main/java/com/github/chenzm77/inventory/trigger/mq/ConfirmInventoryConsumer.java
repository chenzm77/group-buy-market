package com.github.chenzm77.inventory.trigger.mq;

import com.github.chenzm77.inventory.api.dto.ConfirmInventoryCommandDTO;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.CONFIRM_INVENTORY,
        consumerGroup = "inventory-confirm-consumer")
public class ConfirmInventoryConsumer implements RocketMQListener<ConfirmInventoryCommandDTO> {

    @Resource
    private InventoryApplicationService inventoryApplicationService;

    @Override
    public void onMessage(ConfirmInventoryCommandDTO message) {
        inventoryApplicationService.confirmInventory(message);
    }
}
