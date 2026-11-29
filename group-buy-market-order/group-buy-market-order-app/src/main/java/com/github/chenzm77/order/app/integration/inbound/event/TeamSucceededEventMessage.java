package com.github.chenzm77.order.app.integration.inbound.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** groupbuy.event.topic:TeamSucceeded（含 spuId 和 occurredAt） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TeamSucceededEventMessage implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long teamId;
    private Long activityId;
    private Long spuId;
    private Integer teamSize;
    private java.util.List<Long> orderIds;
    private Long occurredAt;
}
