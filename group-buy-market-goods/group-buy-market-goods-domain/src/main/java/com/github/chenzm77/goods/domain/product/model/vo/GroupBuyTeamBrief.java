package com.github.chenzm77.goods.domain.product.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 可参团 team 简要信息（来自 groupbuy-service 的防腐层返回对象）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GroupBuyTeamBrief implements Serializable {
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
