package com.github.chenzm77.order.app.integration.inbound.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * v2.1 MQ 契约：fulfillment-event-topic:FulfillmentShipped（order 本地 consumer 模型）。
 * 与 contracts/mq/schema/fulfillment/FulfillmentShipped-v1.json 一致，不共享 RPC Event。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FulfillmentShippedEventMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private String logisticsCompany;
    private String logisticsNo;
    private Long shippedAt;
}
