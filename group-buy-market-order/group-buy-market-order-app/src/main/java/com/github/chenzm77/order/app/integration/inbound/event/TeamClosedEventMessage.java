package com.github.chenzm77.order.app.integration.inbound.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** v2：groupbuy.event.topic:TeamClosed（删除 skuId，增加 spuId/occurredAt） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TeamClosedEventMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long teamId;
    private Long activityId;
    private Long spuId;
    private String reason;
    private java.util.List<Long> cancelOrderIds;
    private java.util.List<Long> refundOrderIds;
    private Long occurredAt;
}
