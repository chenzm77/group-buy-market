package com.github.chenzm77.inventory.infrastructure.adapter.mq;

import com.github.chenzm77.inventory.domain.event.DomainEvent;
import com.github.chenzm77.inventory.domain.event.DomainEventPublisher;
import com.github.chenzm77.inventory.domain.event.InventoryChangedEvent;
import com.github.chenzm77.inventory.types.common.Constants;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Component
public class RocketMqDomainEventPublisher implements DomainEventPublisher {

    @Resource
    private RocketMQTemplate rocketMQTemplate;

    @Override
    public void publish(DomainEvent event) {
        rocketMQTemplate.convertAndSend(topicMapping(event), event);
    }

    private String topicMapping(DomainEvent event) {
        if (event instanceof InventoryChangedEvent) {
            return Constants.MqTopic.CONFIRM_INVENTORY;
        }
        throw new IllegalArgumentException("未配置领域事件Topic映射: " + event.getClass().getName());
    }
}
