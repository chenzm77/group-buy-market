package com.github.chenzm77.marketing.trigger.mq;

import com.github.chenzm77.marketing.app.integration.inbound.event.OrderCreationCommittedEventMessage;
import com.github.chenzm77.marketing.app.service.OrderCouponApplicationService;
import com.github.chenzm77.marketing.types.common.Constants;
import jakarta.annotation.Resource;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/** 创建成功决策：order-event-topic:OrderCreationCommitted -> OrderCoupon RESERVED->ORDER_CONFIRMED（仅 userCouponId 非空适用） */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.ORDER_EVENT,
        selectorExpression = Constants.MqTag.ORDER_CREATION_COMMITTED,
        consumerGroup = "marketing-order-creation-committed-v1")
public class OrderCreationCommittedEventConsumer implements RocketMQListener<OrderCreationCommittedEventMessage> {

    @Resource
    private OrderCouponApplicationService orderCouponApplicationService;

    @Override
    public void onMessage(OrderCreationCommittedEventMessage message) {
        if (message.getOrderId() == null) {
            throw new IllegalArgumentException("OrderCreationCommitted 缺少必填 orderId");
        }
        if (message.getUserCouponId() == null) {
            return; // 无券订单不适用
        }
        orderCouponApplicationService.confirmOrderCreation(message.getOrderId());
    }
}
