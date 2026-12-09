package com.github.chenzm77.marketing.api.dto;

import java.io.Serializable;
import lombok.Data;

@Data
public class CreateCouponTemplateDTO implements Serializable {
    private Long spuId;
    private Long discountAmount;
    private Long issueTotal;
    private Long perUserLimit;
    private String effectiveType;
    /** 固定有效期的起止时间（Unix 秒，结束时间不含）。 */
    private Long validFrom;
    private Long validUntil;
    private Long validDurationSeconds;
}
