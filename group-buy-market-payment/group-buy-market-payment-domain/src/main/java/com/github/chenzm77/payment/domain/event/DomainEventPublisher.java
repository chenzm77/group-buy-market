package com.github.chenzm77.payment.domain.event;

import com.github.chenzm77.payment.types.event.BaseEvent;

public interface DomainEventPublisher {

    /** 发送领域事件（按 topic 内部映射） */
    void publish(BaseEvent event);

    /** 发送集成事件到 topic:tag，消费者按精确 Tag 订阅 */
    void publish(String topic, String tag, Object event);
}
