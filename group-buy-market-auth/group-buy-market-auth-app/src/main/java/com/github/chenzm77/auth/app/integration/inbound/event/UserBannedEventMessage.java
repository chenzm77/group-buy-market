package com.github.chenzm77.auth.app.integration.inbound.event;

import lombok.Data;

@Data
public class UserBannedEventMessage {
    private Long userId;
    private Long occurredAt;
}
