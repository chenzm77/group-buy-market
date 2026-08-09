package com.github.chenzm77.marketing.domain.lottery.model.aggregate;

import com.github.chenzm77.marketing.types.common.Constants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;

/** v2.1：抽奖活动 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotteryActivity implements Serializable {
    private static final long serialVersionUID = 1L;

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

    public boolean isActive() {
        if (!Constants.LotteryActivityStatus.ACTIVE.equals(status)) {
            return false;
        }
        long now = Instant.now().getEpochSecond();
        return startTime != null && startTime <= now
                && endTime != null && endTime >= now;
    }
}
