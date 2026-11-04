package com.github.chenzm77.search.app.model.result;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 单商品检索结果，承载公共价格和个性化券补价/降级状态。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductSearchItem {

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

