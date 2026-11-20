package com.github.chenzm77.marketing.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 批量补价结果：单个 SPU 的个性化券后展示价 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CouponPriceResultDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long spuId;
    private Boolean couponAvailable;
    private Long userCouponId;
    private Long discountAmount;
    private Long normalCouponPrice;
    private Long groupCouponPrice;
}
