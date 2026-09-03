package com.github.chenzm77.order.app.integration.outbound.command;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * v2.1 MQ 契约：fulfillment.command.topic:CreateFulfillment（order 本地 producer 模型）。
 * 与 contracts/mq/schema/fulfillment/CreateFulfillment-v1.json 一致，不共享 RPC Command/DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateFulfillmentCommand implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
}
