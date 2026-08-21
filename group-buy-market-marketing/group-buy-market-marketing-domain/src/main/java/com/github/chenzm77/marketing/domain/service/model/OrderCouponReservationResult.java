package com.github.chenzm77.marketing.domain.service.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 券 Try 分支的领域结果。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderCouponReservationResult {
    private Long orderId;
    private Long userCouponId;
    private Long discountAmount;
    private String status;
}
