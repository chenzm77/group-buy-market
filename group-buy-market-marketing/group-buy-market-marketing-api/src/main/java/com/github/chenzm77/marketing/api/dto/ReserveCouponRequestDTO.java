package com.github.chenzm77.marketing.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/** 下单前券预留（同步 RPC） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReserveCouponRequestDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String requestId;
    private Long userId;
    private Long userCouponId;
    private Long spuId;
    private Long baseAmount;
}
