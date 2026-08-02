package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.domain.event.OrderCancelledEvent;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Component
@RocketMQMessageListener(topic = "payment.event.topic",
        consumerGroup = "order-payment-success-consumer")
public class PaymentSuccessConsumer implements RocketMQListener<OrderCancelledEvent> {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public void onMessage(OrderCancelledEvent event) {
        orderApplicationService.handlePaymentSuccess(event.getOrderId());
    }
}
