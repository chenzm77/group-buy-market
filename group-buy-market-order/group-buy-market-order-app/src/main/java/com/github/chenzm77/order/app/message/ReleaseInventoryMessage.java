package com.github.chenzm77.order.app.message;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * v2.1 MQ 契约：inventory.command.topic:ReleaseInventory（order 本地 producer 模型）。
 * 与 contracts/mq/schema/inventory/ReleaseInventory-v1.json 一致，不共享 RPC DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReleaseInventoryMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long skuId;
    private Long activityId;
    private Integer quantity;
    private String reason;
}
