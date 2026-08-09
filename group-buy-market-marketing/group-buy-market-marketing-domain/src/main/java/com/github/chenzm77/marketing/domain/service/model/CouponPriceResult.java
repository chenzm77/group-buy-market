package com.github.chenzm77.marketing.domain.service.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CouponPriceResult implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long spuId;
    private Boolean couponAvailable;
    private Long userCouponId;
    private Long discountAmount;
    private Long normalCouponPrice;
    private Long groupCouponPrice;
}
