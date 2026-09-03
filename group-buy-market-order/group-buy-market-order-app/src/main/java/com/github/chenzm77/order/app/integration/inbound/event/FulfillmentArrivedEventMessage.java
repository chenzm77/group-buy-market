package com.github.chenzm77.order.app.integration.inbound.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * v2.1 MQ 契约：fulfillment.event.topic:FulfillmentArrived（order 本地 consumer 模型）。
 * 与 contracts/mq/schema/fulfillment/FulfillmentArrived-v1.json 一致，不共享 RPC Event。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FulfillmentArrivedEventMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long arrivedAt;
}
