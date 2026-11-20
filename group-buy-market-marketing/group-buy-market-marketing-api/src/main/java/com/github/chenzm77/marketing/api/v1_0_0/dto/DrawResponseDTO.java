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
public class DrawResponseDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long drawId;
    private String result; // HIT / NONE
    private Long prizeId;
    private String prizeType;
    private Long userCouponId;
}
