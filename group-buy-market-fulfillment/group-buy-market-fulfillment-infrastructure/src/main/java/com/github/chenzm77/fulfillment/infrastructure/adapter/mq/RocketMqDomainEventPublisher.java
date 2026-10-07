package com.github.chenzm77.fulfillment.infrastructure.adapter.mq;

import com.github.chenzm77.fulfillment.domain.event.DomainEventPublisher;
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
        // v2.1：精确 Tag 发送（如 FulfillmentShipped/FulfillmentArrived），order 端按 Tag 订阅
        rocketMQTemplate.convertAndSend(topic + ":" + tag, event);
    }
}
