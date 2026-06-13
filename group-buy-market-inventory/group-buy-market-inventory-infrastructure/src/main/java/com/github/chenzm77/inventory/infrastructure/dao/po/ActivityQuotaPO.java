package com.github.chenzm77.inventory.infrastructure.dao.po;

import lombok.Data;

@Data
public class ActivityQuotaPO {
    private Long id;
    private Long activityId;
    private Long skuId;
    private Integer totalQuota;
    private Integer availableQuota;
    private Integer lockedQuota;
    private Integer usedQuota;
    private Long createTime;
    private Long updateTime;
}
