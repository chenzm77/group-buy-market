package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.app.integration.inbound.event.RefundRejectedEventMessage;
import com.github.chenzm77.order.types.common.Constants;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

/** v2.1：refund.event.topic:RefundRejected → RECEIVED/REFUND_APPLYING→REFUND_REJECTED（单调退款投影，不倒退） */
@Slf4j
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.REFUND_EVENT,
        selectorExpression = Constants.MqTag.REFUND_REJECTED,
        consumerGroup = "order-refund-rejected-v1")
public class RefundRejectedEventConsumer implements RocketMQListener<RefundRejectedEventMessage> {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public void onMessage(RefundRejectedEventMessage m) {
        if (m.getOrderId() == null) {
            throw new IllegalArgumentException("RefundRejected 缺少必填 orderId");
        }
        orderApplicationService.markRefundRejected(m.getOrderId());
    }
}
