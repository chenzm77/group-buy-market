package com.github.chenzm77.marketing.domain.lottery.model.aggregate;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** v2.1：抽奖奖品（weight 权重；COUPON 奖品关联 couponTemplateId；库存 CAS） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotteryPrize implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long prizeId;
    private Long activityId;
    private String label;
    private Integer displayOrder;
    private String prizeType; // COUPON / NONE
    private Long prizeRefId;
    private Integer weight;
    private Long totalStock;
    private Long availableStock;
    private String status;
    private Long version;

    public boolean hasStock() {
        return availableStock != null && availableStock > 0;
    }

    public boolean isMiss() {
        return "NONE".equals(prizeType);
    }
}
