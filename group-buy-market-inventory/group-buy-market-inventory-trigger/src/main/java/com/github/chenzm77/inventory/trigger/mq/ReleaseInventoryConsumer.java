package com.github.chenzm77.inventory.trigger.mq;

import com.github.chenzm77.inventory.api.dto.ReleaseInventoryCommandDTO;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.RELEASE_INVENTORY,
        consumerGroup = "inventory-release-consumer")
public class ReleaseInventoryConsumer implements RocketMQListener<ReleaseInventoryCommandDTO> {

    @Resource
    private InventoryApplicationService inventoryApplicationService;

    @Override
    public void onMessage(ReleaseInventoryCommandDTO message) {
        inventoryApplicationService.releaseInventory(message);
    }
}
