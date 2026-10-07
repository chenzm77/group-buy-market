package com.github.chenzm77.fulfillment.trigger.mq;

import com.github.chenzm77.fulfillment.app.integration.inbound.command.RefundFulfillmentCommandMessage;
import com.github.chenzm77.fulfillment.app.service.FulfillmentApplicationService;
import com.github.chenzm77.fulfillment.api.dto.RefundFulfillmentCommandDTO;
import com.github.chenzm77.fulfillment.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

/**
 * v2.1：fulfillment.command.topic:RefundFulfillment（精确 Tag；本地消息模型，不共享 RPC DTO）。
 * 订单退款成功后发送，履约单标记 REFUNDED/CLOSED，不回退已发货物流事实。
 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.FULFILLMENT_COMMAND,
        selectorExpression = Constants.MqTag.REFUND_FULFILLMENT,
        consumerGroup = "fulfillment-refund-v1")
public class RefundFulfillmentCommandConsumer implements RocketMQListener<RefundFulfillmentCommandMessage> {

    @Resource
    private FulfillmentApplicationService fulfillmentApplicationService;

    @Override
    public void onMessage(RefundFulfillmentCommandMessage message) {
        fulfillmentApplicationService.refundFulfillment(RefundFulfillmentCommandDTO.builder()
                .orderId(message.getOrderId()).build());
    }
}
