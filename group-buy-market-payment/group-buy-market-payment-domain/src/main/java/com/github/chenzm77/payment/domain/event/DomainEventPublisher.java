package com.github.chenzm77.payment.domain.event;

import com.github.chenzm77.payment.types.event.BaseEvent;

public interface DomainEventPublisher {

    void publish(BaseEvent event);
}
