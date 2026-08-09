package com.github.chenzm77.goods.domain.event.publisher;

public interface DomainEventPublisher {
    void publish(String topic, Object event);

    /** 发送到 topic:tag，消费者按精确 Tag 订阅 */
    void publish(String topic, String tag, Object event);
}
