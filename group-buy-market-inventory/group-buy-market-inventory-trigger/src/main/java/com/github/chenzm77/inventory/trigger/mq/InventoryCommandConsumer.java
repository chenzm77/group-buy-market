package com.github.chenzm77.inventory.trigger.mq;

import com.github.chenzm77.inventory.api.dto.ConfirmInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.RefundInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.ReleaseInventoryCommandDTO;
import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * MQ消费者：监听库存确认/释放/退单命令
 */
@Component
public class InventoryCommandConsumer {

    @Resource
    private InventoryApplicationService inventoryApplicationService;

    @Component
    @RocketMQMessageListener(topic = Constants.MqTopic.CONFIRM_INVENTORY,
            consumerGroup = "inventory-confirm-consumer")
    public class ConfirmInventoryListener implements RocketMQListener<ConfirmInventoryCommandDTO> {
        @Override
        public void onMessage(ConfirmInventoryCommandDTO message) {
            inventoryApplicationService.confirmInventory(message);
        }
    }

    @Component
    @RocketMQMessageListener(topic = Constants.MqTopic.RELEASE_INVENTORY,
            consumerGroup = "inventory-release-consumer")
    public class ReleaseInventoryListener implements RocketMQListener<ReleaseInventoryCommandDTO> {
        @Override
        public void onMessage(ReleaseInventoryCommandDTO message) {
            inventoryApplicationService.releaseInventory(message);
        }
    }

    @Component
    @RocketMQMessageListener(topic = Constants.MqTopic.REFUND_INVENTORY,
            consumerGroup = "inventory-refund-consumer")
    public class RefundInventoryListener implements RocketMQListener<RefundInventoryCommandDTO> {
        @Override
        public void onMessage(RefundInventoryCommandDTO message) {
            inventoryApplicationService.refundInventory(message);
        }
    }
}
