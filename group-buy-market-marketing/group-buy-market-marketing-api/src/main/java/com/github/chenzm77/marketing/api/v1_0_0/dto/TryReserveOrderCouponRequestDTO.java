package com.github.chenzm77.marketing.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 券 TCC Try（orderId 幂等；Order 再断言优惠等于冻结报价） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TryReserveOrderCouponRequestDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long orderId;
    private Long userId;
    private Long userCouponId;
    private Long spuId;
    /** 活动后未减券的应付基准金额 */
    private Long baseAmount;
    /** 期望优惠金额（必须等于冻结报价 couponDiscountAmount） */
    private Long expectedDiscountAmount;
}
