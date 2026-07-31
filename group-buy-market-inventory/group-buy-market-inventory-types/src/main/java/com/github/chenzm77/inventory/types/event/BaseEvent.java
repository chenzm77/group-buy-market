package com.github.chenzm77.inventory.types.event;

import lombok.Getter;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

@Getter
public class BaseEvent implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String eventId;
    private final Long eventTime;

    public BaseEvent() {
        this.eventId = UUID.randomUUID().toString();
        this.eventTime = Instant.now().getEpochSecond();
    }
}
