package com.github.chenzm77.groupbuy.domain.activity.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 活动动态统计读模型（CQRS）。
 * group_buy_team / group_buy_team_member 是事实源，此模型由领域事件驱动更新。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ActivityStats implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long activityId;
    private Long spuId;
    private Integer successTeamCount;
    private Integer activeTeamCount;
    private Integer successMemberCount;
    private Integer joinedMemberCount;
}
