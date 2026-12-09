package com.github.chenzm77.marketing.domain.coupon.model.aggregate;

import com.github.chenzm77.marketing.types.common.Constants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;

/** v2.1：券模板（主数据；用户券保存金额/有效期快照，模板变化不影响已发券） */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CouponTemplate implements Serializable {
    private static final long serialVersionUID = 1L;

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

    public boolean isActive() {
        return Constants.CouponTemplateStatus.ACTIVE.equals(status);
    }

    public boolean issueable() {
        return issuedCount == null || issueTotal == null || issuedCount < issueTotal;
    }

    public void activate() {
        this.status = Constants.CouponTemplateStatus.ACTIVE;
        this.updateTime = Instant.now().getEpochSecond();
    }

    public void stop() {
        this.status = Constants.CouponTemplateStatus.STOPPED;
        this.updateTime = Instant.now().getEpochSecond();
    }

    public boolean canIssueAt(long nowMs) {
        if (!isActive() || !issueable()) return false;
        return Constants.EffectiveType.AFTER_RECEIVE.equals(effectiveType)
                || (Constants.EffectiveType.FIXED_RANGE.equals(effectiveType) && nowMs / 1000 < validUntil);
    }

    public UserCoupon issueTo(long userId, long nowMs) {
        boolean fixed = Constants.EffectiveType.FIXED_RANGE.equals(effectiveType);
        long from = fixed ? Math.multiplyExact(validFrom, 1000L) : nowMs;
        long until = fixed ? Math.multiplyExact(validUntil, 1000L)
                : Math.addExact(nowMs, Math.multiplyExact(validDurationSeconds, 1000L));
        return UserCoupon.builder().templateId(templateId).userId(userId).spuId(spuId)
                .discountAmountSnapshot(discountAmount).status(Constants.CouponStatus.AVAILABLE)
                .receivedAt(nowMs / 1000).validFrom(from).validUntil(until)
                .version(0L).createTime(nowMs / 1000).updateTime(nowMs / 1000).build();
    }
}
