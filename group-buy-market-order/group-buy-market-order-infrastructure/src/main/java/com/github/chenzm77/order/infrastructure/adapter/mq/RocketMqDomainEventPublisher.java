package com.github.chenzm77.order.infrastructure.adapter.mq;

import com.github.chenzm77.order.domain.event.DomainEventPublisher;
import com.github.chenzm77.order.domain.event.OrderCreatedEvent;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.event.BaseEvent;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Component
public class RocketMqDomainEventPublisher implements DomainEventPublisher {

    @Resource
    private RocketMQTemplate rocketMQTemplate;

    @Override
    public void publish(BaseEvent event) {
        rocketMQTemplate.convertAndSend(topicMapping(event), event);
    }

    @Override
    public void sendDelayMessage(BaseEvent event, int delaySeconds) {
        rocketMQTemplate.syncSend(Constants.MqTopic.ORDER_DELAY_CANCEL,
                MessageBuilder.withPayload(event).build(), 3000, delaySeconds);
    }

    private String topicMapping(BaseEvent event) {
        if (event instanceof OrderCreatedEvent) {
            return Constants.MqTopic.ORDER_EVENT;
        }
        throw new IllegalArgumentException("未配置Topic映射: " + event.getClass().getName());
    }
}
