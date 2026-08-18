package com.github.chenzm77.groupbuy.domain.event;

import com.github.chenzm77.groupbuy.types.event.BaseEvent;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 成员释放事件（预留取消/补偿导致 lockedCount 回退）。
 * v2.1：MQ 契约 TeamMemberReleased；previousStatus=PENDING_ORDER 时公开投影不得做"反向加回"。
 */
@Getter
@NoArgsConstructor
public class TeamMemberReleasedEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;

    private Long teamId;
    private Long teamMemberId;
    private Long activityId;
    private Long spuId;
    private Long userId;
    private String previousStatus;
    private Integer remainingSlots;
    private String reason;
    private Long occurredAt;

    public TeamMemberReleasedEvent(Long teamId, Long teamMemberId, Long activityId, Long spuId,
                                   Long userId, String previousStatus, Integer remainingSlots,
                                   String reason, Long occurredAt) {
        super();
        this.teamId = teamId;
        this.teamMemberId = teamMemberId;
        this.activityId = activityId;
        this.spuId = spuId;
        this.userId = userId;
        this.previousStatus = previousStatus;
        this.remainingSlots = remainingSlots;
        this.reason = reason;
        this.occurredAt = occurredAt;
    }
}
