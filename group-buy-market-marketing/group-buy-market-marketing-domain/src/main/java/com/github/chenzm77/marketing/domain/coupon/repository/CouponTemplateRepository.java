package com.github.chenzm77.marketing.domain.coupon.repository;

import com.github.chenzm77.marketing.domain.coupon.model.aggregate.CouponTemplate;

import java.util.List;

public interface CouponTemplateRepository {

    CouponTemplate findById(Long templateId);

    /** 按 spuId 查启用模板（批量补价/发券用） */
    List<CouponTemplate> findActiveBySpuId(Long spuId);

    void save(CouponTemplate template);

    /** 发券时 issued_count+1 CAS（不超 issueTotal） */
    int incrIssuedCount(Long templateId);

    CouponTemplate findForIssue(long templateId);
}
