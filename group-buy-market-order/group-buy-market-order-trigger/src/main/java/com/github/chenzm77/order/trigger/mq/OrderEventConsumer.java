package com.github.chenzm77.order.trigger.mq;

import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.domain.event.OrderCreatedEvent;
import com.github.chenzm77.order.types.common.Constants;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Component
public class OrderEventConsumer {

    @Resource
    private OrderApplicationService orderApplicationService;

    /** 延时关单消息：15 分钟后检查是否仍未支付 */
    @Component
    @RocketMQMessageListener(topic = Constants.MqTopic.ORDER_DELAY_CANCEL, consumerGroup = "order-delay-cancel-consumer")
    public class OrderDelayCancelListener implements RocketMQListener<OrderCreatedEvent> {
        @Override
        public void onMessage(OrderCreatedEvent event) {
            orderApplicationService.handleTeamTimeout(event.getOrderId());
        }
    }
}