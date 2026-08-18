package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import com.github.chenzm77.groupbuy.trigger.mq.message.OrderCreationCommittedMessage;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** 创建成功决策：order.event.topic:OrderCreationCommitted -> 团预留 TRIED->CONFIRMED（仅 GROUP_BUY 适用） */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.ORDER_EVENT,
        selectorExpression = Constants.MqTag.ORDER_CREATION_COMMITTED,
        consumerGroup = "groupbuy-order-creation-committed-v1")
public class OrderCreationCommittedConsumer implements RocketMQListener<OrderCreationCommittedMessage> {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public void onMessage(OrderCreationCommittedMessage message) {
        if (message.getOrderId() == null) {
            throw new IllegalArgumentException("OrderCreationCommitted 缺少必填 orderId");
        }
        if (!"GROUP_BUY".equals(message.getOrderType())) {
            return; // 普通订单不适用
        }
        groupBuyApplicationService.confirmOrderCreation(message.getOrderId());
    }
}
