package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.fulfillment.api.event.FulfillmentArrivedEvent;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/**
 * 消费履约已到货事件：SHIPPED → ARRIVED
 */
@Component
@RocketMQMessageListener(topic = "fulfillment.event.topic",
        consumerGroup = "order-fulfillment-arrived-consumer")
public class FulfillmentArrivedConsumer implements RocketMQListener<FulfillmentArrivedEvent> {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public void onMessage(FulfillmentArrivedEvent event) {
        orderApplicationService.markArrived(event.getOrderId());
    }
}
