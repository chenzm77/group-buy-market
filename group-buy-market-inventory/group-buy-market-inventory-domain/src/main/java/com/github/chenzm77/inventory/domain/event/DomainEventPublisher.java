package com.github.chenzm77.inventory.domain.event;

import com.github.chenzm77.inventory.types.event.BaseEvent;

public interface DomainEventPublisher {

    void publish(BaseEvent event);
}
