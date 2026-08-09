package com.github.chenzm77.groupbuy.domain.event;

import com.github.chenzm77.groupbuy.types.event.BaseEvent;
import lombok.Getter;

/**
 * 成员释放事件（预留取消/补偿导致 lockedCount 回退）。
 * v2.1：MQ 契约 TeamMemberReleased；previousStatus=PENDING_ORDER 时公开投影不得做"反向加回"。
 */
@Getter
public class TeamMemberReleasedEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;

    private final Long teamId;
    private final Long teamMemberId;
    private final Long activityId;
    private final Long skuId;
    private final Long userId;
    private final String previousStatus;
    private final Integer remainingSlots;
    private final String reason;

    public TeamMemberReleasedEvent(Long teamId, Long teamMemberId, Long activityId, Long skuId,
                                   Long userId, String previousStatus, Integer remainingSlots, String reason) {
        super();
        this.teamId = teamId;
        this.teamMemberId = teamMemberId;
        this.activityId = activityId;
        this.skuId = skuId;
        this.userId = userId;
        this.previousStatus = previousStatus;
        this.remainingSlots = remainingSlots;
        this.reason = reason;
    }
}
