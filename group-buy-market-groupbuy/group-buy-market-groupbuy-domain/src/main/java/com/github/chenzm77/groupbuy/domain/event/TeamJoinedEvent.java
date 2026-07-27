package com.github.chenzm77.groupbuy.domain.event;

import com.github.chenzm77.groupbuy.types.event.BaseEvent;
import lombok.Getter;

/**
 * 参团成功事件。
 * 触发：joinedMemberCount +1, ZSet score update
 */
@Getter
public class TeamJoinedEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;

    private final Long teamId;
    private final Long activityId;
    private final Long skuId;
    private final Integer remainingSlots;

    public TeamJoinedEvent(Long teamId, Long activityId, Long skuId, Integer remainingSlots) {
        super();
        this.teamId = teamId;
        this.activityId = activityId;
        this.skuId = skuId;
        this.remainingSlots = remainingSlots;
    }
}
