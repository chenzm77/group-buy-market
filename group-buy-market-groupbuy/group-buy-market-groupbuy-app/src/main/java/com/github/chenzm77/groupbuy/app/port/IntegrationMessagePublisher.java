package com.github.chenzm77.groupbuy.app.port;

/**
 * Application 跨服务集成消息端口。
 * Infrastructure 实现把每条消息写入本地 Outbox，与本地业务状态变化同事务，事务提交后派发。
 * Application 负责确定 topic/tag/businessKey/dedupKey/shardingKey 与延时投递时间；
 * Domain 不注入或调用本端口。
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
