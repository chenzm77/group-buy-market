package com.github.chenzm77.order.app.integration.outbound.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 创建失败决策事件（order-event-topic:OrderCreationAborted，Schema 归 order） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderCreationAbortedEvent implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private String orderType;
    private Long userCouponId;
    private Long activityId;
    private String reasonCode;
    /** epoch 毫秒 */
    private Long occurredAt;
}
