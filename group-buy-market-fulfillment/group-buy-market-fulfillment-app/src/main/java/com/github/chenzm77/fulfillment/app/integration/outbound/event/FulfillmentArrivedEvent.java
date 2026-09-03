package com.github.chenzm77.fulfillment.app.integration.outbound.event;

import lombok.Getter;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/**
 * 履约已到货事件（MQ Event）。
 * 管理员确认到货后由履约服务发布。
 * 定义方：fulfillment 服务。
 * 消费方：order 服务（SHIPPED → ARRIVED）。
 */
@Getter
public class FulfillmentArrivedEvent implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String eventId;
    private final Long orderId;
    private final Long occurredAt;

    public FulfillmentArrivedEvent(Long orderId) {
        this.eventId = UUID.randomUUID().toString();
        this.orderId = orderId;
        this.occurredAt = Instant.now().getEpochSecond();
    }
}
