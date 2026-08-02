package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.domain.event.OrderCancelledEvent;
import com.github.chenzm77.order.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Component
@RocketMQMessageListener(topic = Constants.MqTopic.ORDER_DELAY_CANCEL,
        consumerGroup = "order-delay-cancel-consumer")
public class OrderDelayCancelConsumer implements RocketMQListener<OrderCancelledEvent> {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public void onMessage(OrderCancelledEvent event) {
        orderApplicationService.handleTimeoutCancel(event.getOrderId());
    }
}
