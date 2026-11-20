package com.github.chenzm77.goods.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WaitingTeamDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long teamId;
    private Long activityId;
    private Long skuId;
    private Long leaderUserId;
    private Integer targetCount;
    private Integer lockedCount;
    private Integer paidCount;
    private Integer remainingCount;
    private String status;
    private Long expireTime;
}
