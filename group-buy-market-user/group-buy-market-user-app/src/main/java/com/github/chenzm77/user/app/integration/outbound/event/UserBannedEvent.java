package com.github.chenzm77.user.app.integration.outbound.event;

import lombok.Value;

@Value
public class UserBannedEvent {
    Long userId;
    long occurredAt;
}
