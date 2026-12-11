package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.app.integration.inbound.event.OrderCreationCommittedEventMessage;
import com.github.chenzm77.groupbuy.app.service.GroupReservationApplicationService;
import com.github.chenzm77.groupbuy.types.common.Constants;
import jakarta.annotation.Resource;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.ORDER_EVENT,
        selectorExpression = Constants.MqTag.ORDER_CREATION_COMMITTED,
        consumerGroup = "groupbuy-order-creation-committed-v1")
public class OrderCreationCommittedEventConsumer implements RocketMQListener<OrderCreationCommittedEventMessage> {

    @Resource
    private GroupReservationApplicationService reservations;

    @Override
    public void onMessage(OrderCreationCommittedEventMessage message) {
        if (message.getOrderId() == null) throw new IllegalArgumentException("OrderCreationCommitted 缺少必填 orderId");
        if (!"GROUP_BUY".equals(message.getOrderType())) return;
        reservations.confirmOrderCreation(message.getOrderId());
    }
}