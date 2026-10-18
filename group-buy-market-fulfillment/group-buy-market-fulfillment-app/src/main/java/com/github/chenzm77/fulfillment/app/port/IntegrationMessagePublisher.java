package com.github.chenzm77.fulfillment.app.port;

/** Application 的集成消息发布端口；消息与业务数据同事务写入本地 Outbox。 */
public interface IntegrationMessagePublisher {
    void publish(String topic, String tag, Object payload,
                 String businessKey, String dedupKey, String shardingKey);
}
