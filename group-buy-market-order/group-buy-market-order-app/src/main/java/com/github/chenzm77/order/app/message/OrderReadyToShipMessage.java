package com.github.chenzm77.order.app.message;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 订单首次进入 WAIT_SHIP 事实（发送 order.event.topic:OrderReadyToShip，Schema 归 order） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderReadyToShipMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long spuId;
    private Long skuId;
    private Long activityId;
    private String orderType;
    private Integer quantity;
}
