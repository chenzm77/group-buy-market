package com.github.chenzm77.groupbuy.app.integration.outbound.event;

import com.github.chenzm77.groupbuy.types.event.BaseEvent;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Collections;
import java.util.List;

/**
 * 成团事件。MQ Tag: TeamSucceeded。
 * 触发：activeTeamCount -1, successTeamCount +1, successMemberCount +teamSize, ZSet ZREM。
 * 携带 orderIds（供 order 推进各订单进入 WAIT_SHIP）。
 * JSON 字段与原 domain.event.TeamSucceededEvent 完全相同。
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