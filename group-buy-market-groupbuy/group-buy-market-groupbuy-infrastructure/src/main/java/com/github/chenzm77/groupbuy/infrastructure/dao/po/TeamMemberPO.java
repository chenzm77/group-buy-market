package com.github.chenzm77.groupbuy.infrastructure.dao.po;

import lombok.Data;

@Data
public class TeamMemberPO {
    private Long id;
    private Long teamId;
    private Long activityId;
    private Long userId;
    private Long orderId;
    private String requestId;
    private String role;
    private String status;
    private Long createTime;
    private Long updateTime;
    private Long version;
}
