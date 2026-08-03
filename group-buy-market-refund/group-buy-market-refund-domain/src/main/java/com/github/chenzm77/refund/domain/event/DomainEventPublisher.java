package com.github.chenzm77.refund.domain.event;

public interface DomainEventPublisher {
    void publish(String topic, Object event);
}
