package com.github.chenzm77.inventory.domain.event;

public interface DomainEventPublisher {

    void publish(DomainEvent event);
}
