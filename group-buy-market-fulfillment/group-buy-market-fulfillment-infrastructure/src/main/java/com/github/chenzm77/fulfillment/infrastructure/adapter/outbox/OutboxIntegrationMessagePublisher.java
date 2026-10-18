package com.github.chenzm77.fulfillment.infrastructure.adapter.outbox;

import com.github.chenzm77.fulfillment.app.port.IntegrationMessagePublisher;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

/** 只负责将 Application 发布的消息交给 OutboxWriter，不直接发送 MQ。 */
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
