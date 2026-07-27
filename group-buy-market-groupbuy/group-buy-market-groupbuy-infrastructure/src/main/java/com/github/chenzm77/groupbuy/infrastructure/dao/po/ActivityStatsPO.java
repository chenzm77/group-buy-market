package com.github.chenzm77.groupbuy.infrastructure.dao.po;

import lombok.Data;

@Data
public class ActivityStatsPO {
    private Long id;
    private Long activityId;
    private Long spuId;
    private Integer successTeamCount;
    private Integer activeTeamCount;
    private Integer successMemberCount;
    private Integer joinedMemberCount;
    private Integer version;
    private Long createTime;
    private Long updateTime;
}
