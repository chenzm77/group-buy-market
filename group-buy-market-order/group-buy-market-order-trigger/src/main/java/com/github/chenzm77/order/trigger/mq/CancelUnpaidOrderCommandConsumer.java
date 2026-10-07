package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.integration.inbound.command.CancelUnpaidOrderCommandMessage;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

/** Consumes the delayed command that closes an unpaid order. */
@Component
@RocketMQMessageListener(
        topic = Constants.MqTopic.ORDER_COMMAND,
        selectorExpression = Constants.MqTag.CANCEL_UNPAID_ORDER,
        consumerGroup = "order-cancel-unpaid-v1")
public class CancelUnpaidOrderCommandConsumer implements RocketMQListener<CancelUnpaidOrderCommandMessage> {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public void onMessage(CancelUnpaidOrderCommandMessage message) {
        if (message.getOrderId() == null) {
            throw new IllegalArgumentException("CancelUnpaidOrder requires orderId");
        }
        orderApplicationService.handleCancelUnpaidOrder(
                message.getOrderId(), message.getExpectedStatus(), message.getDeadlineAt());
    }
}