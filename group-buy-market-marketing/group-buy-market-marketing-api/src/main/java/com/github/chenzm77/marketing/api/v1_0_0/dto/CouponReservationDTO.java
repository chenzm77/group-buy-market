package com.github.chenzm77.marketing.api.v1_0_0.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CouponReservationDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String requestId;
    private Long userCouponId;
    private Long orderId;
    private Long spuId;
    private Long discountAmount;
    private String status;
}
