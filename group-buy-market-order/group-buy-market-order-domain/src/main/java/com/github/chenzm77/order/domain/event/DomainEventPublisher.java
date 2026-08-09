package com.github.chenzm77.order.domain.event;

/** 通用消息发布接口，支持任意 payload（DTO/Event），通过 topic 路由 */
public interface DomainEventPublisher {

    void publish(String topic, Object payload);

    /** 发送到 topic:tag，消费者按精确 Tag 订阅 */
    void publish(String topic, String tag, Object payload);

    void sendDelayMessage(String topic, Object payload, int delaySeconds);
}
