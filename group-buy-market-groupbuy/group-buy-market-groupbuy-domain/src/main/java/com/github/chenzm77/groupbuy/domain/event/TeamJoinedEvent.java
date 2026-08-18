package com.github.chenzm77.groupbuy.domain.event;

import com.github.chenzm77.groupbuy.types.event.BaseEvent;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 参团成功事件。
 * 触发：joinedMemberCount +1, ZSet score update
 */
@Getter
@NoArgsConstructor
public class TeamJoinedEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;

    private Long teamId;
    private Long teamMemberId;
    private Long activityId;
    private Long spuId;
    private Long userId;
    private Integer lockedCount;
    private Integer remainingSlots;
    private Long occurredAt;

    public TeamJoinedEvent(Long teamId, Long teamMemberId, Long activityId, Long spuId,
                           Long userId, Integer lockedCount, Integer remainingSlots, Long occurredAt) {
        super();
        this.teamId = teamId;
        this.teamMemberId = teamMemberId;
        this.activityId = activityId;
        this.spuId = spuId;
        this.userId = userId;
        this.lockedCount = lockedCount;
        this.remainingSlots = remainingSlots;
        this.occurredAt = occurredAt;
    }
}
