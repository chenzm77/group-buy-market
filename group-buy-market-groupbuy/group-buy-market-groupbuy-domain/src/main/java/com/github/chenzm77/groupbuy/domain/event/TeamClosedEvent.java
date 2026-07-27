package com.github.chenzm77.groupbuy.domain.event;

import com.github.chenzm77.groupbuy.types.event.BaseEvent;
import lombok.Getter;

/**
 * 团关闭/超时事件。
 * 触发：activeTeamCount -1, ZSet ZREM
 */
@Getter
public class TeamClosedEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;

    private final Long teamId;
    private final Long activityId;
    private final Long skuId;
    private final String reason; // TIMEOUT / CANCELED

    public TeamClosedEvent(Long teamId, Long activityId, Long skuId, String reason) {
        super();
        this.teamId = teamId;
        this.activityId = activityId;
        this.skuId = skuId;
        this.reason = reason;
    }
}
