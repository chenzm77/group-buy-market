package com.github.chenzm77.groupbuy.domain.event;

import com.github.chenzm77.groupbuy.types.event.BaseEvent;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Collections;
import java.util.List;

/**
 * 成团事件。
 * 触发：activeTeamCount -1, successTeamCount +1, successMemberCount +teamSize, ZSet ZREM。
 * v2.1：携带 orderIds（MQ 契约 TeamSucceeded 必填字段，来自已绑定成员），供 order 推进各订单进入 WAIT_SHIP。
 */
@Getter
@NoArgsConstructor
public class TeamSucceededEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;

    private Long teamId;
    private Long activityId;
    private Long spuId;
    private Integer teamSize;
    private List<Long> orderIds;
    private Long occurredAt;

    public TeamSucceededEvent(Long teamId, Long activityId, Long spuId, Integer teamSize,
                              List<Long> orderIds, Long occurredAt) {
        super();
        this.teamId = teamId;
        this.activityId = activityId;
        this.spuId = spuId;
        this.teamSize = teamSize;
        this.orderIds = orderIds == null ? Collections.emptyList() : orderIds;
        this.occurredAt = occurredAt;
    }
}
