package com.github.chenzm77.groupbuy.domain.event;

import com.github.chenzm77.groupbuy.types.event.BaseEvent;
import lombok.Getter;

/**
 * 开团成功事件。
 * 触发：activeTeamCount +1, joinedMemberCount +1, ZSet add
 */
@Getter
public class TeamCreatedEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;

    private final Long teamId;
    private final Long activityId;
    private final Long skuId;
    private final Long leaderUserId;
    private final Integer targetCount;

    public TeamCreatedEvent(Long teamId, Long activityId, Long skuId, Long leaderUserId, Integer targetCount) {
        super();
        this.teamId = teamId;
        this.activityId = activityId;
        this.skuId = skuId;
        this.leaderUserId = leaderUserId;
        this.targetCount = targetCount;
    }
}
