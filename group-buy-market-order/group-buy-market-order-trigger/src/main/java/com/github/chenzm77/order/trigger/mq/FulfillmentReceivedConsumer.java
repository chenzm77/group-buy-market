package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.domain.event.OrderCancelledEvent;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Component
@RocketMQMessageListener(topic = "fulfillment.event.topic",
        consumerGroup = "order-fulfillment-received-consumer")
public class FulfillmentReceivedConsumer implements RocketMQListener<OrderCancelledEvent> {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public void onMessage(OrderCancelledEvent event) {
        orderApplicationService.markReceived(event.getOrderId());
    }
}
