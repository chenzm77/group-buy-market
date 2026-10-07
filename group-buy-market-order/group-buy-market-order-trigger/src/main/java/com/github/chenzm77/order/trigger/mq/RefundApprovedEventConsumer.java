package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.app.integration.inbound.event.RefundApprovedEventMessage;
import com.github.chenzm77.order.types.common.Constants;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

/** v2.1：refund.event.topic:RefundApproved → RECEIVED/REFUND_APPLYING→REFUNDING（单调退款投影） */
@Slf4j
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.REFUND_EVENT,
        selectorExpression = Constants.MqTag.REFUND_APPROVED,
        consumerGroup = "order-refund-approved-v1")
public class RefundApprovedEventConsumer implements RocketMQListener<RefundApprovedEventMessage> {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public void onMessage(RefundApprovedEventMessage m) {
        if (m.getOrderId() == null) {
            throw new IllegalArgumentException("RefundApproved 缺少必填 orderId");
        }
        orderApplicationService.markRefunding(m.getOrderId());
    }
}
