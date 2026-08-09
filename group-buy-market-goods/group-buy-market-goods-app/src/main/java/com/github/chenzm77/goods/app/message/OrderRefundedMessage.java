package com.github.chenzm77.goods.app.message;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 订单首次进入 REFUNDED 事实（消费 order.event.topic:OrderRefunded，Schema 归 order） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderRefundedMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private String refundId;
    private Long orderId;
    private Long spuId;
    private Long skuId;
    private Long activityId;
    private String orderType;
    private Integer quantity;
}
