package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.domain.event.OrderCancelledEvent;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Component
@RocketMQMessageListener(topic = "groupbuy.event.topic",
        consumerGroup = "order-group-success-consumer")
public class GroupTeamSuccessConsumer implements RocketMQListener<OrderCancelledEvent> {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public void onMessage(OrderCancelledEvent event) {
        orderApplicationService.handleGroupSuccessForOrder(event.getOrderId());
    }
}
