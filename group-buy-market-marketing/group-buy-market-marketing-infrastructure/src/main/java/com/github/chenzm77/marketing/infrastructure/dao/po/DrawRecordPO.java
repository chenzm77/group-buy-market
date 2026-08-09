package com.github.chenzm77.marketing.infrastructure.dao.po;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DrawRecordPO {
    private Long drawId;
    private String requestId;
    private Long activityId;
    private Long userId;
    private Long prizeId;
    private String result;
    private String randomValue;
    private Long userCouponId;
    private Long createTime;
}
