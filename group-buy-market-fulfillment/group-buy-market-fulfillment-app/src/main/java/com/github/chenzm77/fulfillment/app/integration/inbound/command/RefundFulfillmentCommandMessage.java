package com.github.chenzm77.fulfillment.app.integration.inbound.command;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * v2.1 MQ 契约：fulfillment.command.topic:RefundFulfillment（本地 consumer 模型）。
 * 与 contracts/mq/schema/fulfillment/RefundFulfillment-v1.json 一致，不共享 RPC Command/DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RefundFulfillmentCommandMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private String refundId;
    private Long orderId;
    private String reason;
}
