package com.github.chenzm77.groupbuy.domain.event;

import com.github.chenzm77.groupbuy.types.event.BaseEvent;
import lombok.Getter;

@Getter
public class GroupTeamSuccessEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;
    private final Long teamId;
    private final Long activityId;
    private final Long skuId;
    private final Integer totalCount;

    public GroupTeamSuccessEvent(Long teamId, Long activityId, Long skuId, Integer totalCount) {
        super();
        this.teamId = teamId;
        this.activityId = activityId;
        this.skuId = skuId;
        this.totalCount = totalCount;
    }
}
