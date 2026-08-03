package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.service.OrderApplicationService;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.Map;

@Component
@RocketMQMessageListener(topic = "refund.event.topic",
        consumerGroup = "order-refund-succeeded-consumer")
public class RefundSucceededConsumer implements RocketMQListener<Map> {

    @Resource
    private OrderApplicationService orderApplicationService;

    @Override
    public void onMessage(Map event) {
        Long orderId = toLong(event.get("orderId"));
        if (orderId != null) orderApplicationService.handleRefundSucceeded(orderId);
    }

    private Long toLong(Object v) {
        if (v instanceof Number) return ((Number) v).longValue();
        return null;
    }
}
