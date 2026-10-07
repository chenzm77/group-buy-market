package com.github.chenzm77.goods.infrastructure.adapter.outbox;

import com.github.chenzm77.goods.app.port.IntegrationMessagePublisher;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

@Component
public class OutboxIntegrationMessagePublisher implements IntegrationMessagePublisher {
    @Resource
    private OutboxWriter outboxWriter;

    @Override
    public void publish(String topic, String tag, Object payload,
                        String businessKey, String dedupKey, String shardingKey) {
        outboxWriter.publish(topic, tag, payload, businessKey, dedupKey, shardingKey);
    }
}
