package com.github.chenzm77.goods.trigger.mq;

import com.github.chenzm77.goods.app.message.OrderRefundedMessage;
import com.github.chenzm77.goods.app.service.SalesProjectionService;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** 消费 order 销售事实：订单进入 REFUNDED → 销量投影 refunded+ */
@Component
@RocketMQMessageListener(topic = "order.event.topic",
        selectorExpression = "OrderRefunded",
        consumerGroup = "goods-order-refunded-v2")
public class OrderRefundedConsumer implements RocketMQListener<OrderRefundedMessage> {

    @Resource
    private SalesProjectionService salesProjectionService;

    @Override
    public void onMessage(OrderRefundedMessage message) {
        salesProjectionService.handleOrderRefunded(message);
    }
}
