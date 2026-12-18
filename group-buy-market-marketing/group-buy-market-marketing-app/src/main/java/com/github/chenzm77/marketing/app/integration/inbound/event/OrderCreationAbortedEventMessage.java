package com.github.chenzm77.marketing.app.integration.inbound.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 创建失败决策事件（order-event-topic:OrderCreationAborted，本地 consumer 模型） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderCreationAbortedEventMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private String orderType;
    private Long userCouponId;
    private Long activityId;
    private String reasonCode;
    private Long occurredAt;
}
