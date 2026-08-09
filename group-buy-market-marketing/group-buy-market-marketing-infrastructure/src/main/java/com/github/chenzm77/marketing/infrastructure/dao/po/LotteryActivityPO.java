package com.github.chenzm77.marketing.infrastructure.dao.po;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotteryActivityPO {
    private Long activityId;
    private String name;
    private Long startTime;
    private Long endTime;
    private String status;
    private Integer dailyDrawLimit;
    private Integer totalDrawLimit;
    private String eligibilityRuleJson;
    private Long version;
    private Long createTime;
    private Long updateTime;
}
