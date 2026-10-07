package com.github.chenzm77.order.infrastructure.adapter.outbox;

import com.github.chenzm77.order.app.port.IntegrationMessagePublisher;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

/** Outbox-backed implementation of the application's integration-message port. */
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