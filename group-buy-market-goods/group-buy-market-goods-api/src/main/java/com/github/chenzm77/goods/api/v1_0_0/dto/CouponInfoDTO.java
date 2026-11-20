package com.github.chenzm77.goods.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 商品详情中的用户可用券展示模型。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CouponInfoDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long userCouponId;
    private Long templateId;
    private Long spuId;
    private Long discountAmount;
    private Long validUntil;
}
