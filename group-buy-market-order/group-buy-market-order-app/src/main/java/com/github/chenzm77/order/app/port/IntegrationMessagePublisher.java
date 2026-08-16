package com.github.chenzm77.order.app.port;

/**
 * Application port for cross-service commands and events.
 * The infrastructure implementation persists every message in the local Outbox.
 */
public interface IntegrationMessagePublisher {

    void publish(String topic, Object payload);

    void publish(String topic, String tag, Object payload);

    void publish(String topic, String tag, Object payload,
                 String businessKey, String dedupKey, String shardingKey);

    void publishDelay(String topic, String tag, Object payload,
                      String businessKey, String dedupKey, String shardingKey,
                      long deliverAtEpochSecond);
}
