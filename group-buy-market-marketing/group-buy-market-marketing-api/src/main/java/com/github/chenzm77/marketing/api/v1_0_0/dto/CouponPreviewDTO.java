package com.github.chenzm77.marketing.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * v2.1 阶段 5-A：券预览结果（下单权威计价用）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CouponPreviewDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long userCouponId;
    private Long spuId;
    /** 该券可抵扣金额（分） */
    private Long discountAmount;
    /** 是否可用（校验通过） */
    private Boolean available;
}
