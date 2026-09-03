package com.github.chenzm77.search.app.integration.inbound.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductChangedEventMessage implements Serializable {
    private static final long serialVersionUID = 1L;
    @Builder.Default private String eventId = UUID.randomUUID().toString();
    private Long spuId;
    private String changeType;
    @Builder.Default private Long occurredAt = System.currentTimeMillis() / 1000;
}