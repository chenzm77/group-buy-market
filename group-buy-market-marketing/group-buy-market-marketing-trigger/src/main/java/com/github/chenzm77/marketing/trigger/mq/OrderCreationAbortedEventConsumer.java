package com.github.chenzm77.marketing.trigger.mq;

import com.github.chenzm77.marketing.app.integration.inbound.event.OrderCreationAbortedEventMessage;
import com.github.chenzm77.marketing.app.service.OrderCouponApplicationService;
import com.github.chenzm77.marketing.types.common.Constants;
import jakarta.annotation.Resource;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/** 创建失败决策：order-event-topic:OrderCreationAborted -> OrderCoupon RESERVED->CREATION_CANCELLED + 释放券 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.ORDER_EVENT,
        selectorExpression = Constants.MqTag.ORDER_CREATION_ABORTED,
        consumerGroup = "marketing-order-creation-aborted-v1")
public class OrderCreationAbortedEventConsumer implements RocketMQListener<OrderCreationAbortedEventMessage> {

    @Resource
    private OrderCouponApplicationService orderCouponApplicationService;

    @Override
    public void onMessage(OrderCreationAbortedEventMessage message) {
        if (message.getOrderId() == null) {
            throw new IllegalArgumentException("OrderCreationAborted 缺少必填 orderId");
        }
        if (message.getUserCouponId() != null) {
            orderCouponApplicationService.cancelOrderCreation(message.getOrderId());
        }
    }
}
