package com.github.chenzm77.groupbuy.infrastructure.dao.po;

import lombok.Data;

@Data
public class GroupOrderReservationPO {
    private Long id;
    private Long orderId;
    private Long spuId;
    private Long activityId;
    private Long userId;
    private String groupAction;
    private Long targetTeamId;
    private Integer targetCount;
    private Long expireSeconds;
    private Long teamId;
    private Long teamMemberId;
    private String resourceFingerprint;
    private String status;
    private String cancelReason;
    private Long version;
    private Long createTime;
    private Long updateTime;
}
