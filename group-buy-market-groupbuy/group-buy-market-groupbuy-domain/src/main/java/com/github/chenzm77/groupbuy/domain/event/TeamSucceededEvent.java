package com.github.chenzm77.groupbuy.domain.event;

import com.github.chenzm77.groupbuy.types.event.BaseEvent;
import lombok.Getter;

/**
 * 成团事件。
 * 触发：activeTeamCount -1, successTeamCount +1, successMemberCount +teamSize, ZSet ZREM
 */
@Getter
public class TeamSucceededEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;

    private final Long teamId;
    private final Long activityId;
    private final Long skuId;
    private final Integer teamSize;

    public TeamSucceededEvent(Long teamId, Long activityId, Long skuId, Integer teamSize) {
        super();
        this.teamId = teamId;
        this.activityId = activityId;
        this.skuId = skuId;
        this.teamSize = teamSize;
    }
}
