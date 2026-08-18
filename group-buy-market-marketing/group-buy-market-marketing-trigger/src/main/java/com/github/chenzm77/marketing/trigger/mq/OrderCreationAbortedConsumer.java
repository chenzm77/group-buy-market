package com.github.chenzm77.marketing.trigger.mq;

import com.github.chenzm77.marketing.app.service.MarketingApplicationService;
import com.github.chenzm77.marketing.trigger.mq.message.OrderCreationAbortedMessage;
import com.github.chenzm77.marketing.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** 创建失败决策：order.event.topic:OrderCreationAborted -> OrderCoupon RESERVED->CREATION_CANCELLED + 释放券 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.ORDER_EVENT,
        selectorExpression = Constants.MqTag.ORDER_CREATION_ABORTED,
        consumerGroup = "marketing-order-creation-aborted-v1")
public class OrderCreationAbortedConsumer implements RocketMQListener<OrderCreationAbortedMessage> {

    @Resource
    private MarketingApplicationService marketingApplicationService;

    @Override
    public void onMessage(OrderCreationAbortedMessage message) {
        if (message.getOrderId() == null) {
            throw new IllegalArgumentException("OrderCreationAborted 缺少必填 orderId");
        }
        marketingApplicationService.cancelOrderCreation(message.getOrderId());
    }
}
