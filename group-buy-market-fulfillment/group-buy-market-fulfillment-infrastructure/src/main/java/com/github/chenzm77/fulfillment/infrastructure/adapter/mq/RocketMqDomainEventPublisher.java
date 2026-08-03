package com.github.chenzm77.fulfillment.infrastructure.adapter.mq;

import com.github.chenzm77.fulfillment.domain.event.DomainEventPublisher;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Component
public class RocketMqDomainEventPublisher implements DomainEventPublisher {

    @Resource
    private RocketMQTemplate rocketMQTemplate;

    @Override
    public void publish(String topic, Object event) {
        rocketMQTemplate.convertAndSend(topic, event);
    }
}
