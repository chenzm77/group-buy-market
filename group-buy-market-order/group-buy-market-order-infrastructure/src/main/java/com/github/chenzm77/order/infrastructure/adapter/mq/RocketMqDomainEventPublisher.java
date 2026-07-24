package com.github.chenzm77.order.infrastructure.adapter.mq;

import com.github.chenzm77.order.domain.event.DomainEventPublisher;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Component
public class RocketMqDomainEventPublisher implements DomainEventPublisher {

    @Resource
    private RocketMQTemplate rocketMQTemplate;

    @Override
    public void publish(String topic, Object payload) {
        rocketMQTemplate.convertAndSend(topic, payload);
    }

    @Override
    public void sendDelayMessage(String topic, Object payload, int delaySeconds) {
        rocketMQTemplate.syncSend(topic,
                MessageBuilder.withPayload(payload).build(), 3000, delaySeconds);
    }
}
