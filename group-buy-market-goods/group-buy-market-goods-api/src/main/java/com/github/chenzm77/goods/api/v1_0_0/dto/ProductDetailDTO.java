package com.github.chenzm77.goods.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductDetailDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long spuId;
    private String spuName;
    private String mainImage;
    private List<String> carouselImages;
    private List<String> detailImages;
    private List<String> tags;
    private Long sales;
    private Integer status;
    private List<SpecKeyDTO> specKeys;
    private List<SkuDTO> skus;
    private ActivityDTO activity;
    private ActivityStatsDTO activityStats;
    private List<WaitingTeamDTO> topWaitingTeams;
    /** 当前登录用户在本 SPU 下可用的券；匿名用户或无券时为空。 */
    private List<CouponInfoDTO> availableCoupons;
    /** v2.1：库存服务是否可用（不可用时禁止购买） */
    private Boolean inventoryAvailable;
    /** v2.1：拼团统计是否可用 */
    private Boolean groupbuyStatsAvailable;
    /** v2.1：个性化券查询是否成功；匿名访问为 true。 */
    private Boolean couponInfoAvailable;
}
