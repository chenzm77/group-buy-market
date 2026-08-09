package com.github.chenzm77.marketing.infrastructure.dao.po;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CouponTemplatePO {
    private Long templateId;
    private Long spuId;
    private Long discountAmount;
    private String effectiveType;
    private Long validFrom;
    private Long validUntil;
    private Long validDurationSeconds;
    private Long issueTotal;
    private Long issuedCount;
    private Long perUserLimit;
    private String status;
    private Long version;
    private Long createTime;
    private Long updateTime;
}
