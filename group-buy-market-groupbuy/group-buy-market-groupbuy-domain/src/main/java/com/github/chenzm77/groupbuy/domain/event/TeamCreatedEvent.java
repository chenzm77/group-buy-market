package com.github.chenzm77.groupbuy.domain.event;

import com.github.chenzm77.groupbuy.types.event.BaseEvent;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 开团成功事件。
 * 触发：activeTeamCount +1, joinedMemberCount +1, ZSet add
 */
@Getter
@NoArgsConstructor
public class TeamCreatedEvent extends BaseEvent {
    private static final long serialVersionUID = 1L;

    private Long teamId;
    private Long activityId;
    private Long spuId;
    private Long leaderUserId;
    private Integer targetCount;
    private Integer lockedCount;
    private Long expireAt;
    private Long occurredAt;

    public TeamCreatedEvent(Long teamId, Long activityId, Long spuId, Long leaderUserId,
                            Integer targetCount, Integer lockedCount, Long expireAt, Long occurredAt) {
        super();
        this.teamId = teamId;
        this.activityId = activityId;
        this.spuId = spuId;
        this.leaderUserId = leaderUserId;
        this.targetCount = targetCount;
        this.lockedCount = lockedCount;
        this.expireAt = expireAt;
        this.occurredAt = occurredAt;
    }
}
