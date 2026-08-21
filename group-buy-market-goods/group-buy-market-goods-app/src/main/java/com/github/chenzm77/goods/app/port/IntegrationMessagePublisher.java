package com.github.chenzm77.goods.app.port;

/**
 * Goods 对外集成消息发布端口。
 * Application 只描述要发布的业务消息；Infrastructure 负责把消息写入本地 Outbox。
 */
public interface IntegrationMessagePublisher {

    void publish(String topic, String tag, Object payload,
                 String businessKey, String dedupKey, String shardingKey);
}
