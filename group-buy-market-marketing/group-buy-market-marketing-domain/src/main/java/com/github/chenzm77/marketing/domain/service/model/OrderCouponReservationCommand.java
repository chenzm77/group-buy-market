package com.github.chenzm77.marketing.domain.service.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 创建订单时预占用户券的领域命令。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderCouponReservationCommand {
    private Long orderId;
    private Long userId;
    private Long userCouponId;
    private Long spuId;
    private Long baseAmount;
    private Long expectedDiscountAmount;
}
