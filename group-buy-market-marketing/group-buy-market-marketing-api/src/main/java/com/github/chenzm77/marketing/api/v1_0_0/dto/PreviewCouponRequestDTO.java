package com.github.chenzm77.marketing.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * v2.1 阶段 5-A：下单计价前券预览（只校验，不改变券状态）。
 * 与 reserveCoupon 的区别：preview 不预留，供权威计价在真正预留前校验券有效性并得到优惠金额。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PreviewCouponRequestDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long userId;
    private Long userCouponId;
    private Long spuId;
    /** 券后基数：即商品活动后金额（分），用于校验券优惠不超过订单金额 */
    private Long baseAmount;
}
