package com.github.chenzm77.marketing.infrastructure.adapter.repository;

import com.github.chenzm77.marketing.domain.coupon.model.aggregate.CouponTemplate;
import com.github.chenzm77.marketing.domain.coupon.repository.CouponTemplateRepository;
import com.github.chenzm77.marketing.infrastructure.dao.mapper.MarketingMapper;
import com.github.chenzm77.marketing.infrastructure.dao.po.CouponTemplatePO;
import com.github.chenzm77.marketing.infrastructure.util.segment.SegmentBizTag;
import com.github.chenzm77.marketing.infrastructure.util.segment.SegmentIdGenerator;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;
import java.util.List;
import java.util.stream.Collectors;

@Repository
public class CouponTemplateRepositoryImpl implements CouponTemplateRepository {

    @Resource
    private MarketingMapper mapper;

    @Resource
    private SegmentIdGenerator idGenerator;

    @Override
    public CouponTemplate findById(Long templateId) {
        return toEntity(mapper.selectCouponTemplateById(templateId));
    }

    @Override
    public List<CouponTemplate> findActiveBySpuId(Long spuId) {
        return mapper.selectActiveCouponTemplateBySpuId(spuId).stream()
                .map(this::toEntity).collect(Collectors.toList());
    }

    @Override
    public void save(CouponTemplate template) {
        if (template.getTemplateId() == null) {
            template.setTemplateId(idGenerator.nextId(SegmentBizTag.COUPON_TEMPLATE));
            mapper.insertCouponTemplate(toPO(template));
        } else {
            mapper.updateCouponTemplate(toPO(template));
        }
    }

    @Override
    public int incrIssuedCount(Long templateId) {
        return mapper.incrCouponTemplateIssued(templateId);
    }

    private CouponTemplate toEntity(CouponTemplatePO p) {
        if (p == null) return null;
        return CouponTemplate.builder()
                .templateId(p.getTemplateId()).spuId(p.getSpuId()).discountAmount(p.getDiscountAmount())
                .effectiveType(p.getEffectiveType()).validFrom(p.getValidFrom()).validUntil(p.getValidUntil())
                .validDurationSeconds(p.getValidDurationSeconds()).issueTotal(p.getIssueTotal())
                .issuedCount(p.getIssuedCount()).perUserLimit(p.getPerUserLimit())
                .status(p.getStatus()).version(p.getVersion()).createTime(p.getCreateTime())
                .updateTime(p.getUpdateTime()).build();
    }

    private CouponTemplatePO toPO(CouponTemplate t) {
        return CouponTemplatePO.builder()
                .templateId(t.getTemplateId()).spuId(t.getSpuId()).discountAmount(t.getDiscountAmount())
                .effectiveType(t.getEffectiveType()).validFrom(t.getValidFrom()).validUntil(t.getValidUntil())
                .validDurationSeconds(t.getValidDurationSeconds()).issueTotal(t.getIssueTotal())
                .issuedCount(t.getIssuedCount()).perUserLimit(t.getPerUserLimit())
                .status(t.getStatus()).version(t.getVersion()).createTime(t.getCreateTime())
                .updateTime(t.getUpdateTime()).build();
    }

    @Override
    public CouponTemplate findForIssue(long templateId) {
        return toEntity(mapper.selectCouponTemplateForUpdate(templateId));
    }
}
