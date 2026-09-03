package com.github.chenzm77.fulfillment.app.integration.outbound.event;

import lombok.Getter;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/**
 * 履约已发货事件（MQ Event）。
 * 管理员发货后由履约服务发布。
 * 定义方：fulfillment 服务。
 * 消费方：order 服务（WAIT_SHIP → SHIPPED）。
 */
@Getter
public class FulfillmentShippedEvent implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String eventId;
    private final Long orderId;
    private final String logisticsCompany;
    private final String logisticsNo;
    private final Long occurredAt;

    public FulfillmentShippedEvent(Long orderId, String logisticsCompany, String logisticsNo) {
        this.eventId = UUID.randomUUID().toString();
        this.orderId = orderId;
        this.logisticsCompany = logisticsCompany;
        this.logisticsNo = logisticsNo;
        this.occurredAt = Instant.now().getEpochSecond();
    }
}
