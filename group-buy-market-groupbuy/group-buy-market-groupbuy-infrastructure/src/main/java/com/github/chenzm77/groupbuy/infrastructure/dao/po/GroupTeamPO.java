package com.github.chenzm77.groupbuy.infrastructure.dao.po;

import lombok.Data;

@Data
public class GroupTeamPO {
    private Long id;
    private Long activityId;
    private Long spuId;
    private Long skuId;
    private Long leaderUserId;
    private Integer targetCount;
    private Integer lockedCount;
    private Integer paidCount;
    private Integer refundCount;
    private Integer hasRefundAfterSuccess;
    private String status;
    private Long expireTime;
    private Long createTime;
    private Long updateTime;
    private Long version;
}
