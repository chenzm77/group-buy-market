package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.fulfillment.api.event.FulfillmentShippedEvent;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * 消费履约已发货事件：WAIT_SHIP → SHIPPED
 */
@Component
@RocketMQMessageListener(topic = "fulfillment.event.topic",
        consumerGroup = "order-fulfillment-shipped-consumer")
public class FulfillmentShippedConsumer implements RocketMQListener<FulfillmentShippedEvent> {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public void onMessage(FulfillmentShippedEvent event) {
        orderApplicationService.markShipped(event.getOrderId());
    }
}