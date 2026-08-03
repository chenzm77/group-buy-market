package com.github.chenzm77.fulfillment.domain.event;

public interface DomainEventPublisher {
    void publish(String topic, Object event);
}
