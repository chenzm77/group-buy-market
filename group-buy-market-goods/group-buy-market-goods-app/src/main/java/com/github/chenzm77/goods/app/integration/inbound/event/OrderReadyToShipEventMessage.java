package com.github.chenzm77.goods.app.integration.inbound.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** v2：订单首次进入 WAIT_SHIP 事实（销量 totalQuantity，删除单 SKU） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderReadyToShipEventMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long spuId;
    private Long activityId;
    private String orderType;
    private Integer totalQuantity;
    private Long occurredAt;
}