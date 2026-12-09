package com.github.chenzm77.marketing.domain.lottery.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.marketing.domain.coupon.model.aggregate.CouponTemplate;
import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;
import com.github.chenzm77.marketing.domain.coupon.repository.CouponTemplateRepository;
import com.github.chenzm77.marketing.domain.coupon.repository.UserCouponRepository;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.*;
import com.github.chenzm77.marketing.domain.lottery.repository.*;
import com.github.chenzm77.marketing.types.enums.ResponseCode;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.random.RandomGenerator;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public class LotteryDrawService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private final LotteryActivityRepository activities;
    private final LotteryPrizeRepository prizes;
    private final DrawRecordRepository draws;
    private final CouponTemplateRepository templates;
    private final UserCouponRepository coupons;
    private final RandomGenerator random;

    @Autowired
    public LotteryDrawService(LotteryActivityRepository activities, LotteryPrizeRepository prizes,
                              DrawRecordRepository draws, CouponTemplateRepository templates, UserCouponRepository coupons) {
        this(activities, prizes, draws, templates, coupons, new SecureRandom());
    }

    public DrawRecord draw(String requestId, long userId, long activityId) {
        if (requestId == null || requestId.isBlank() || requestId.length() > 128) {
            throw failure(ResponseCode.INVALID_PARAMETER);
        }
        LotteryActivity activity = activities.findForDraw(activityId);
        if (activity == null)
            throw failure(ResponseCode.LOTTERY_ACTIVITY_NOT_FOUND);
        // 同一用户在同一活动的请求串行，重试先返回原结果，即使此时已停办或次数已用完。
        LocalDate day = LocalDate.now(BUSINESS_ZONE);
        draws.lockParticipation(activityId, userId, day);
        DrawRecord previous = draws.findByRequestId(activityId, userId, requestId);
        if (previous != null) {
            log.debug("event=marketing.draw.reused userId={} lotteryActivityId={}", userId, activityId);
            return previous;
        }
        if (!activity.isActive())
            throw failure(ResponseCode.LOTTERY_ACTIVITY_INVALID);
        day = LocalDate.now(BUSINESS_ZONE);
        if (!draws.consumeDraw(activity, userId, day))
            throw failure(ResponseCode.LOTTERY_LIMIT_EXCEEDED);

        List<LotteryPrize> pool = prizes.findByActivityId(activityId);
        LotteryPrize miss = pool.stream().filter(LotteryPrize::isMiss).findFirst()
                .orElseThrow(() -> failure(ResponseCode.LOTTERY_ACTIVITY_INVALID));
        long totalWeight = pool.stream().mapToLong(LotteryPrize::getWeight).sum();
        long offset = random.nextLong(totalWeight);
        LotteryPrize selected = pick(pool, offset);
        UserCoupon coupon = selected.isMiss() ? null : awardCoupon(selected, userId);
        DrawRecord result = new DrawRecord();
        if (coupon == null) {
            result.initNone(requestId, activityId, userId, String.valueOf(offset));
            result.setPrizeId(miss.getPrizeId());
        } else {
            result.initHit(requestId, activityId, userId, selected.getPrizeId(), String.valueOf(offset),
                    coupon.getUserCouponId());
        }
        draws.save(result);
        if (coupon == null) {
            log.info("event=marketing.draw.none.staged userId={} lotteryActivityId={}", userId, activityId);
        } else {
            log.info("event=marketing.draw.hit.staged userId={} lotteryActivityId={} prizeId={}", userId, activityId, result.getPrizeId());
        }
        return result;
    }

    public int remaining(long activityId, long userId) {
        LotteryActivity activity = activities.findById(activityId);
        if (activity == null || !activity.isActive()) return 0;
        return draws.remainingDraws(activity, userId, LocalDate.now(BUSINESS_ZONE));
    }

    private LotteryPrize pick(List<LotteryPrize> pool, long offset) {
        for (LotteryPrize prize : pool) {
            offset -= prize.getWeight();
            if (offset < 0) return prize;
        }
        throw failure(ResponseCode.LOTTERY_ACTIVITY_INVALID);
    }

    private UserCoupon awardCoupon(LotteryPrize prize, long userId) {
        if (!prize.hasStock()) return null;
        // 同一模板可能被多个活动引用。模板行锁保护总量和每人限领，发券事务使用 READ_COMMITTED。
        CouponTemplate template = templates.findForIssue(prize.getPrizeRefId());
        long now = System.currentTimeMillis();
        if (template == null || !template.canIssueAt(now)
                || coupons.countByUserAndTemplate(userId, template.getTemplateId()) >= template.getPerUserLimit()) {
            return null;
        }
        if (prizes.casDeductStock(prize.getPrizeId()) != 1) return null;
        if (templates.incrIssuedCount(template.getTemplateId()) != 1) throw failure(ResponseCode.COUPON_TEMPLATE_INVALID);
        UserCoupon coupon = template.issueTo(userId, now);
        coupons.save(coupon);
        return coupon;
    }

    private AppException failure(ResponseCode code) {
        return new AppException(code.getCode(), code.getInfo(), code.getCategory());
    }
}
