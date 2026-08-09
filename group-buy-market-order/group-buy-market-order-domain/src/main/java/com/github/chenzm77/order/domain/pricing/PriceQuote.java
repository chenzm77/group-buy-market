package com.github.chenzm77.order.domain.pricing;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * v2.1 阶段 5-A：订单权威计价结果（瞬时值对象，下单前计算）。
 *
 * 计价规则：goodsAmount = dealUnitPrice * quantity；
 * payableAmount = max(0, goodsAmount - couponDiscountAmount)。
 * 金额单位均为分；quotedAt 为 Unix epoch 毫秒。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PriceQuote implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long spuId;
    private Long skuId;
    private Long activityId;
    private String orderType;
    private Integer quantity;

    /** 原价单价（普通价） */
    private Long originalUnitPrice;
    /** 成交单价（普通价或活动价） */
    private Long dealUnitPrice;

    /** 原价小计 = originalUnitPrice * quantity */
    private Long goodsOriginalAmount;
    /** 活动优惠 = (originalUnitPrice - dealUnitPrice) * quantity */
    private Long activityDiscountAmount;

    private Long userCouponId;
    /** 券优惠（preview 校验通过后的可抵扣金额） */
    private Long couponDiscountAmount;

    /** 最终应付 = max(0, dealAmount - couponDiscountAmount) */
    private Long payableAmount;
    /** 计价规则版本 */
    private String priceRuleVersion;
    /** 报价时间（epoch 毫秒） */
    private Long quotedAt;
    /** 活动成团人数（开团 targetCount 来源，非拼团为 null） */
    private Integer groupSize;

    /** 商品活动后金额 = dealUnitPrice * quantity（含活动价，未减券） */
    public Long goodsDealAmount() {
        return goodsOriginalAmount - (activityDiscountAmount == null ? 0L : activityDiscountAmount);
    }
}
