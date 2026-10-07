package com.github.chenzm77.groupbuy.infrastructure.adapter.outbox;

import com.github.chenzm77.groupbuy.app.port.IntegrationMessagePublisher;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

/**
 * Outbox 支撑的集成消息端口实现：每条消息先写本地 Outbox，与业务同事务，提交后派发。
 * 不识别具体 Event/Command 类型，topic/tag/businessKey/dedupKey/shardingKey/delay 全由 Application 决定。
 */
@Component
public class OutboxIntegrationMessagePublisher implements IntegrationMessagePublisher {

    @Resource
    private OutboxWriter outboxWriter;

    @Override
    public void publish(String topic, Object payload) {
        outboxWriter.publish(topic, null, payload, null, null, null);
    }

    @Override
    public void publish(String topic, String tag, Object payload) {
        outboxWriter.publish(topic, tag, payload, null, null, null);
    }

    @Override
    public void publish(String topic, String tag, Object payload,
                        String businessKey, String dedupKey, String shardingKey) {
        outboxWriter.publish(topic, tag, payload, businessKey, dedupKey, shardingKey);
    }

    @Override
    public void publishDelay(String topic, String tag, Object payload,
                             String businessKey, String dedupKey, String shardingKey,
                             long deliverAtEpochSecond) {
        outboxWriter.publishDelay(topic, tag, payload, businessKey,
                dedupKey, shardingKey, deliverAtEpochSecond);
    }
}
