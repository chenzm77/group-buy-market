package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.app.integration.inbound.event.RefundSucceededEventMessage;
import com.github.chenzm77.order.types.common.Constants;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

/**
 * v2.1：refund.event.topic:RefundSucceeded → 首次 REFUNDED 并产生五类退款 Outbox。
 * 幂等由订单状态/CAS 决定：重复消息 App 返回 no-op，不重复产生退款副作用。
 */
@Slf4j
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.REFUND_EVENT,
        selectorExpression = Constants.MqTag.REFUND_SUCCEEDED,
        consumerGroup = "order-refund-succeeded-v1")
public class RefundSucceededEventConsumer implements RocketMQListener<RefundSucceededEventMessage> {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public void onMessage(RefundSucceededEventMessage m) {
        if (m.getOrderId() == null || m.getRefundId() == null) {
            throw new IllegalArgumentException("RefundSucceeded 缺少必填 orderId/refundId");
        }
        orderApplicationService.handleRefundSucceeded(m.getOrderId(), m.getRefundId());
    }
}
