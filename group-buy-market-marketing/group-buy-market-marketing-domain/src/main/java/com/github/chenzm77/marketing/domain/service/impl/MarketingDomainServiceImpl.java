package com.github.chenzm77.marketing.domain.service.impl;

import com.github.chenzm77.marketing.domain.coupon.model.aggregate.CouponTemplate;
import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;
import com.github.chenzm77.marketing.domain.coupon.repository.CouponTemplateRepository;
import com.github.chenzm77.marketing.domain.coupon.repository.UserCouponRepository;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.DrawRecord;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.LotteryActivity;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.LotteryPrize;
import com.github.chenzm77.marketing.domain.lottery.repository.DrawRecordRepository;
import com.github.chenzm77.marketing.domain.lottery.repository.LotteryActivityRepository;
import com.github.chenzm77.marketing.domain.lottery.repository.LotteryPrizeRepository;
import com.github.chenzm77.marketing.domain.service.MarketingDomainService;
import com.github.chenzm77.marketing.domain.service.model.CouponPriceResult;
import com.github.chenzm77.marketing.domain.service.model.SpuPriceContext;
import com.github.chenzm77.marketing.types.common.Constants;
import com.github.chenzm77.marketing.types.enums.ResponseCode;
import com.github.chenzm77.marketing.types.exception.AppException;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
public class MarketingDomainServiceImpl implements MarketingDomainService {

    @Resource
    private UserCouponRepository userCouponRepository;

    @Resource
    private CouponTemplateRepository couponTemplateRepository;

    @Resource
    private LotteryActivityRepository lotteryActivityRepository;

    @Resource
    private LotteryPrizeRepository lotteryPrizeRepository;

    @Resource
    private DrawRecordRepository drawRecordRepository;

    @Override
    public Long previewCoupon(Long userId, Long userCouponId, Long spuId, Long baseAmount) {
        UserCoupon coupon = userCouponRepository.findById(userCouponId);
        if (coupon == null) {
            throw new AppException(ResponseCode.COUPON_NOT_FOUND);
        }
        if (!userId.equals(coupon.getUserId())) {
            throw new AppException(ResponseCode.COUPON_STATUS_INVALID);
        }
        if (!spuId.equals(coupon.getSpuId())) {
            throw new AppException(ResponseCode.COUPON_NOT_MATCH_SPU);
        }
        if (!coupon.isEffective()) {
            throw new AppException(ResponseCode.COUPON_EXPIRED);
        }
        // 券已被其他订单预留/锁定：明确不可用，禁止静默按原价下单
        if (!coupon.isAvailable()) {
            throw new AppException(ResponseCode.COUPON_STATUS_INVALID);
        }
        long discount = coupon.getDiscountAmountSnapshot() == null ? 0L : coupon.getDiscountAmountSnapshot();
        if (baseAmount != null && discount > baseAmount) {
            throw new AppException(ResponseCode.COUPON_STATUS_INVALID.getCode(), "券优惠金额超过订单金额");
        }
        return discount;
    }

    @Override
    public java.util.List<UserCoupon> findAvailableCoupons(Long userId, Long spuId) {
        return userCouponRepository.findAvailableByUserAndSpu(userId, spuId);
    }

    @Override
    public List<CouponPriceResult> batchQueryBestCouponPrice(Long userId, List<SpuPriceContext> contexts) {
        List<CouponPriceResult> results = new ArrayList<>();
        if (contexts == null) {
            return results;
        }
        for (SpuPriceContext ctx : contexts) {
            List<UserCoupon> coupons = userCouponRepository.findAvailableByUserAndSpu(userId, ctx.getSpuId());
            UserCoupon best = coupons.stream()
                    .filter(c -> c.isAvailable() && c.isEffective())
                    .max(Comparator.comparing(UserCoupon::getDiscountAmountSnapshot))
                    .orElse(null);
            if (best == null) {
                results.add(CouponPriceResult.builder()
                        .spuId(ctx.getSpuId()).couponAvailable(false).build());
                continue;
            }
            long discount = best.getDiscountAmountSnapshot() == null ? 0L : best.getDiscountAmountSnapshot();
            Long normalCouponPrice = ctx.getNormalMinPrice() == null ? null
                    : Math.max(0, ctx.getNormalMinPrice() - discount);
            Long groupCouponPrice = ctx.getGroupMinPrice() == null ? null
                    : Math.max(0, ctx.getGroupMinPrice() - discount);
            results.add(CouponPriceResult.builder()
                    .spuId(ctx.getSpuId()).couponAvailable(true)
                    .userCouponId(best.getUserCouponId()).discountAmount(discount)
                    .normalCouponPrice(normalCouponPrice).groupCouponPrice(groupCouponPrice)
                    .build());
        }
        return results;
    }

    @Override
    public DrawRecord draw(String requestId, Long userId, Long lotteryActivityId) {
        DrawRecord existing = drawRecordRepository.findByRequestId(requestId);
        if (existing != null) {
            return existing; // requestId 幂等
        }
        LotteryActivity activity = lotteryActivityRepository.findById(lotteryActivityId);
        if (activity == null || !activity.isActive()) {
            throw new AppException(ResponseCode.LOTTERY_ACTIVITY_INVALID);
        }
        List<LotteryPrize> prizes = lotteryPrizeRepository.findByActivityId(lotteryActivityId);
        String randomValue = String.valueOf(new SecureRandom().nextLong());
        LotteryPrize picked = pickByWeight(prizes);

        if (picked == null || !picked.hasStock() || Constants.LotteryPrizeType.NONE.equals(picked.getPrizeType())) {
            DrawRecord none = new DrawRecord();
            none.initNone(requestId, lotteryActivityId, userId, randomValue);
            drawRecordRepository.save(none);
            return none;
        }

        // COUPON 奖品：CAS 扣库存；没抢到按 NONE
        int deducted = lotteryPrizeRepository.casDeductStock(picked.getPrizeId());
        if (deducted != 1) {
            DrawRecord none = new DrawRecord();
            none.initNone(requestId, lotteryActivityId, userId, randomValue);
            drawRecordRepository.save(none);
            return none;
        }
        // 发券 + DrawRecord 同事务
        UserCoupon newCoupon = issueCoupon(picked.getPrizeRefId(), userId);
        DrawRecord hit = new DrawRecord();
        hit.initHit(requestId, lotteryActivityId, userId, picked.getPrizeId(), randomValue,
                newCoupon == null ? null : newCoupon.getUserCouponId());
        drawRecordRepository.save(hit);
        return hit;
    }

    private LotteryPrize pickByWeight(List<LotteryPrize> prizes) {
        if (prizes == null || prizes.isEmpty()) {
            return null;
        }
        int totalWeight = prizes.stream()
                .filter(p -> p.getWeight() != null && p.getWeight() > 0)
                .mapToInt(LotteryPrize::getWeight)
                .sum();
        if (totalWeight <= 0) {
            return null;
        }
        int rand = new SecureRandom().nextInt(totalWeight);
        int acc = 0;
        for (LotteryPrize p : prizes) {
            if (p.getWeight() == null || p.getWeight() <= 0) {
                continue;
            }
            acc += p.getWeight();
            if (rand < acc) {
                return p;
            }
        }
        return prizes.get(prizes.size() - 1);
    }

    private UserCoupon issueCoupon(Long templateId, Long userId) {
        if (templateId == null) {
            return null;
        }
        CouponTemplate tpl = couponTemplateRepository.findById(templateId);
        if (tpl == null || !tpl.isActive() || !tpl.issueable()) {
            throw new AppException(ResponseCode.COUPON_TEMPLATE_INVALID);
        }
        if (tpl.getPerUserLimit() != null) {
            int issued = userCouponRepository.countByUserAndTemplate(userId, templateId);
            if (issued >= tpl.getPerUserLimit()) {
                throw new AppException(ResponseCode.COUPON_TEMPLATE_INVALID.getCode(), "领券数量已达上限");
            }
        }
        couponTemplateRepository.incrIssuedCount(templateId);
        long nowMs = Instant.now().toEpochMilli();
        long validUntilMs = tpl.getValidDurationSeconds() != null
                ? nowMs + tpl.getValidDurationSeconds() * 1000 : nowMs + 7 * 24 * 3600 * 1000L;
        UserCoupon coupon = UserCoupon.builder()
                .templateId(templateId).userId(userId).spuId(tpl.getSpuId())
                .discountAmountSnapshot(tpl.getDiscountAmount())
                .status(Constants.CouponStatus.AVAILABLE)
                .receivedAt(Instant.now().getEpochSecond())
                .validFrom(nowMs).validUntil(validUntilMs)
                .version(0L).createTime(Instant.now().getEpochSecond())
                .updateTime(Instant.now().getEpochSecond())
                .build();
        userCouponRepository.save(coupon);
        return coupon;
    }

}
