package com.github.chenzm77.groupbuy.domain.event;

import com.github.chenzm77.groupbuy.types.event.BaseEvent;
import lombok.Getter;

import java.util.Collections;
import java.util.List;

/**
 * 成团事件。
 * 触发：activeTeamCount -1, successTeamCount +1, successMemberCount +teamSize, ZSet ZREM。
 * v2.1：携带 orderIds（MQ 契约 TeamSucceeded 必填字段，来自已绑定成员），供 order 推进各订单进入 WAIT_SHIP。
 */
@Getter
public class TeamSucceededEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;

    private final Long teamId;
    private final Long activityId;
    private final Long skuId;
    private final Integer teamSize;
    private final List<Long> orderIds;

    public TeamSucceededEvent(Long teamId, Long activityId, Long skuId, Integer teamSize, List<Long> orderIds) {
        super();
        this.teamId = teamId;
        this.activityId = activityId;
        this.skuId = skuId;
        this.teamSize = teamSize;
        this.orderIds = orderIds == null ? Collections.emptyList() : orderIds;
    }
}
