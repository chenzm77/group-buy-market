package com.github.chenzm77.fulfillment.domain.event;

public interface DomainEventPublisher {
    void publish(String topic, Object event);

    /** v2.1：精确 Tag 发送（messageType 与 Tag 一致，禁止无 Tag 裸发） */
    void publish(String topic, String tag, Object event);
}
