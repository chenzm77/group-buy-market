package com.github.chenzm77.search.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductItemDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long spuId;
    private String spuName;
    private String mainImage;
    private Long minPrice;
    private Long activityMinPrice;
    private Long sortPrice;
    private Long sales;
    private Integer activityStatus;

    // ===== v2.1 个性化券后价（5-D） =====
    private Long couponMinPrice;
    private Long groupCouponMinPrice;
    private Long displayPrice;
    private String displayPriceType; // NORMAL / GROUP / COUPON / GROUP_COUPON
    private Long bestCouponDiscount;
    private Boolean couponAvailable;
    /** marketing 不可用时置 true，返回公共价 */
    private Boolean couponPriceUnavailable;
}
