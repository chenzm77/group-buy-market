package com.github.chenzm77.refund.infrastructure.adapter.mq;

import com.github.chenzm77.refund.domain.event.DomainEventPublisher;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

@Component
public class RocketMqDomainEventPublisher implements DomainEventPublisher {

    @Resource
    private RocketMQTemplate rocketMQTemplate;

    @Override
    public void publish(String topic, Object event) {
        rocketMQTemplate.convertAndSend(topic, event);
    }

    @Override
    public void publish(String topic, String tag, Object event) {
        rocketMQTemplate.convertAndSend(topic + ":" + tag, event);
    }
}
