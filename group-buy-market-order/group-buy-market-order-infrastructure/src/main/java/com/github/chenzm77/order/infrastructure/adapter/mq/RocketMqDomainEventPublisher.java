package com.github.chenzm77.order.infrastructure.adapter.mq;

import com.github.chenzm77.order.domain.event.DomainEventPublisher;
import com.github.chenzm77.order.infrastructure.adapter.publish.ReliableMessagePublisher;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

@Component
public class RocketMqDomainEventPublisher implements DomainEventPublisher {

    @Resource
    private RocketMQTemplate rocketMQTemplate;

    @Resource
    private ReliableMessagePublisher reliableMessagePublisher;

    @Override
    public void publish(String topic, Object payload) {
        rocketMQTemplate.convertAndSend(topic, payload);
    }

    @Override
    public void publish(String topic, String tag, Object payload) {
        // v2.1：精确 Tag 发送 + mq_publish_record 可靠发布账本
        reliableMessagePublisher.publish(topic, tag, payload, null);
    }

    @Override
    public void sendDelayMessage(String topic, Object payload, int delaySeconds) {
        rocketMQTemplate.syncSend(topic,
                MessageBuilder.withPayload(payload).build(), 3000, toDelayLevel(delaySeconds));
    }

    /**
     * RocketMQ 默认 18 级延时：1s 5s 10s 30s 1m 2m 3m 4m 5m 6m 7m 8m 9m 10m 20m 30m 1h 2h。
     * 把业务秒数向上取整到不小于它的最近档位，保证不提前触发；消费端再以 deadlineAt/expectedStatus 为准。
     */
    private int toDelayLevel(int delaySeconds) {
        if (delaySeconds <= 1) return 1;
        if (delaySeconds <= 5) return 2;
        if (delaySeconds <= 10) return 3;
        if (delaySeconds <= 30) return 4;
        if (delaySeconds <= 60) return 5;
        if (delaySeconds <= 2 * 60) return 6;
        if (delaySeconds <= 3 * 60) return 7;
        if (delaySeconds <= 4 * 60) return 8;
        if (delaySeconds <= 5 * 60) return 9;
        if (delaySeconds <= 6 * 60) return 10;
        if (delaySeconds <= 7 * 60) return 11;
        if (delaySeconds <= 8 * 60) return 12;
        if (delaySeconds <= 9 * 60) return 13;
        if (delaySeconds <= 10 * 60) return 14;
        if (delaySeconds <= 20 * 60) return 15;
        if (delaySeconds <= 30 * 60) return 16;
        if (delaySeconds <= 60 * 60) return 17;
        return 18;
    }
}
