package com.github.chenzm77.goods.trigger.mq;

import com.github.chenzm77.goods.app.integration.inbound.event.OrderReadyToShipEventMessage;
import com.github.chenzm77.goods.app.service.SalesProjectionService;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

/** 消费 order 销售事实：订单进入 WAIT_SHIP → 销量投影 effective+ */
@Component
@RocketMQMessageListener(topic = "order.event.topic",
        selectorExpression = "OrderReadyToShip",
        consumerGroup = "goods-order-ready-to-ship-v2")
public class OrderReadyToShipEventConsumer implements RocketMQListener<OrderReadyToShipEventMessage> {

    @Resource
    private SalesProjectionService salesProjectionService;

    @Override
    public void onMessage(OrderReadyToShipEventMessage message) {
        salesProjectionService.handleOrderReadyToShip(message);
    }
}