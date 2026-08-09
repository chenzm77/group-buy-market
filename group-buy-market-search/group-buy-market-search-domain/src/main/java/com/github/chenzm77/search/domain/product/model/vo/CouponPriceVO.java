package com.github.chenzm77.search.domain.product.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 个性化券后价（搜索补价结果，映射 marketing 批量补价） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CouponPriceVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long spuId;
    private Boolean couponAvailable;
    private Long userCouponId;
    private Long discountAmount;
    private Long normalCouponPrice;
    private Long groupCouponPrice;
}
