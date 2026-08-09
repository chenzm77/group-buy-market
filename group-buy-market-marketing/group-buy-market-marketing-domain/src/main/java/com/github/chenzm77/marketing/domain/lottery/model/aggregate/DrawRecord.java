package com.github.chenzm77.marketing.domain.lottery.model.aggregate;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;

/** v2.1：抽奖记录（requestId 幂等；保存 randomValue 审计；COUPON 奖品和发券同事务） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DrawRecord implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long drawId;
    private String requestId;
    private Long activityId;
    private Long userId;
    private Long prizeId;
    private String result; // HIT / NONE
    private String randomValue;
    private Long userCouponId;
    private Long createTime;

    public void initHit(String requestId, Long activityId, Long userId, Long prizeId, String randomValue, Long userCouponId) {
        this.requestId = requestId;
        this.activityId = activityId;
        this.userId = userId;
        this.prizeId = prizeId;
        this.result = "HIT";
        this.randomValue = randomValue;
        this.userCouponId = userCouponId;
        this.createTime = Instant.now().getEpochSecond();
    }

    public void initNone(String requestId, Long activityId, Long userId, String randomValue) {
        this.requestId = requestId;
        this.activityId = activityId;
        this.userId = userId;
        this.result = "NONE";
        this.randomValue = randomValue;
        this.createTime = Instant.now().getEpochSecond();
    }
}
