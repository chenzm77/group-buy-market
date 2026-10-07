package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.app.integration.inbound.event.RefundAppliedEventMessage;
import com.github.chenzm77.order.types.common.Constants;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

/** v2.1：refund.event.topic:RefundApplied → RECEIVED→REFUND_APPLYING（单调退款投影） */
@Slf4j
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.REFUND_EVENT,
        selectorExpression = Constants.MqTag.REFUND_APPLIED,
        consumerGroup = "order-refund-applied-v1")
public class RefundAppliedEventConsumer implements RocketMQListener<RefundAppliedEventMessage> {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public void onMessage(RefundAppliedEventMessage m) {
        if (m.getOrderId() == null) {
            throw new IllegalArgumentException("RefundApplied 缺少必填 orderId");
        }
        orderApplicationService.markRefundApplying(m.getOrderId());
    }
}
