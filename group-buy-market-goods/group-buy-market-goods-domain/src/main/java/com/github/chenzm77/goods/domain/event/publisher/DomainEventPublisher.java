package com.github.chenzm77.goods.domain.event.publisher;

public interface DomainEventPublisher {
    void publish(String topic, Object event);
}
