package com.github.chenzm77.marketing.app.integration.inbound.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 创建成功决策事件（order.event.topic:OrderCreationCommitted，本地 consumer 模型） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderCreationCommittedEventMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private String orderType;
    private Long userCouponId;
    private Long activityId;
    private Long occurredAt;
}
