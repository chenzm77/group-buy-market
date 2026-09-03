package com.github.chenzm77.order.app.integration.outbound.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** v2：order.event.topic:OrderReadyToShip（销量 totalQuantity，删除单 SKU） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderReadyToShipEvent implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long spuId;
    private Long activityId;
    private String orderType;
    private Integer totalQuantity;
    private Long occurredAt;
}
