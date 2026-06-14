package com.github.chenzm77.order.domain.event;

import com.github.chenzm77.order.types.event.BaseEvent;

public interface DomainEventPublisher {

    void publish(BaseEvent event);

    void sendDelayMessage(BaseEvent event, int delaySeconds);
}
