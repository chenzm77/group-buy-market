package com.github.chenzm77.groupbuy.domain.event;

import com.github.chenzm77.groupbuy.types.event.BaseEvent;

public interface DomainEventPublisher {
    void publish(BaseEvent event);
}
