package com.github.chenzm77.groupbuy.trigger.mq;

import com.github.chenzm77.groupbuy.app.service.GroupBuyApplicationService;
import com.github.chenzm77.groupbuy.trigger.mq.message.OrderCreationAbortedMessage;
import com.github.chenzm77.groupbuy.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** 创建失败决策：order.event.topic:OrderCreationAborted -> 团预留 TRIED->CANCELLED + 关闭临时团/减位 */
@Component
@RocketMQMessageListener(topic = Constants.MqTopic.ORDER_EVENT,
        selectorExpression = Constants.MqTag.ORDER_CREATION_ABORTED,
        consumerGroup = "groupbuy-order-creation-aborted-v1")
public class OrderCreationAbortedConsumer implements RocketMQListener<OrderCreationAbortedMessage> {

    @Resource
    private GroupBuyApplicationService groupBuyApplicationService;

    @Override
    public void onMessage(OrderCreationAbortedMessage message) {
        if (message.getOrderId() == null) {
            throw new IllegalArgumentException("OrderCreationAborted 缺少必填 orderId");
        }
        groupBuyApplicationService.cancelOrderCreation(message.getOrderId());
    }
}
