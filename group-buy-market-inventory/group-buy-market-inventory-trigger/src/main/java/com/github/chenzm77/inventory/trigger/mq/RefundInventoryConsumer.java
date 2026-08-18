package com.github.chenzm77.inventory.trigger.mq;

import com.github.chenzm77.inventory.app.service.InventoryApplicationService;
import com.github.chenzm77.inventory.trigger.mq.message.RefundInventoryMessage;
import com.github.chenzm77.inventory.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * v2：inventory.command.topic:RefundInventory -> SOLD/RESERVED/ORDER_CONFIRMED 退款（REFUNDED）。
 * 拼团支付未成团时从 locked 回 available 属正常分支。
 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.INVENTORY_COMMAND,
        selectorExpression = Constants.MqTag.REFUND_INVENTORY,
        consumerGroup = "inventory-refund-v2")
public class RefundInventoryConsumer implements RocketMQListener<RefundInventoryMessage> {

    @Resource
    private InventoryApplicationService inventoryApplicationService;

    @Override
    public void onMessage(RefundInventoryMessage message) {
        if (message.getOrderId() == null || message.getRefundId() == null) {
            throw new IllegalArgumentException("RefundInventory 缺少必填 orderId/refundId");
        }
        inventoryApplicationService.refundOrderInventory(message.getRefundId(), message.getOrderId());
    }
}
