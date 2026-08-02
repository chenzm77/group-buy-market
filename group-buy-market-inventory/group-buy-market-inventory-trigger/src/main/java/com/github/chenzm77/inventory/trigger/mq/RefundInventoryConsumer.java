package com.github.chenzm77.inventory.trigger.mq;

import com.github.chenzm77.inventory.api.dto.RefundInventoryCommandDTO;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.REFUND_INVENTORY,
        consumerGroup = "inventory-refund-consumer")
public class RefundInventoryConsumer implements RocketMQListener<RefundInventoryCommandDTO> {

    @Resource
    private InventoryApplicationService inventoryApplicationService;

    @Override
    public void onMessage(RefundInventoryCommandDTO message) {
        inventoryApplicationService.refundInventory(message);
    }
}
