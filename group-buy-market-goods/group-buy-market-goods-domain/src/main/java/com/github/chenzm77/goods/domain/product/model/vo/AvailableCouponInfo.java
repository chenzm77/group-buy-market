package com.github.chenzm77.goods.domain.product.model.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Goods 上下文理解的可用券信息，隔离 Marketing RPC DTO。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AvailableCouponInfo {
    private Long userCouponId;
    private Long templateId;
    private Long spuId;
    private Long discountAmount;
    private Long validUntil;
}
