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

    /** 券预留超时（毫秒） */
    private static final long RESERVATION_EXPIRE_MS = 5 * 60 * 1000;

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
    public UserCoupon reserveCoupon(String requestId, Long userId, Long userCouponId, Long spuId, Long baseAmount) {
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
        if (baseAmount != null && coupon.getDiscountAmountSnapshot() != null
                && coupon.getDiscountAmountSnapshot() > baseAmount) {
            throw new AppException(ResponseCode.COUPON_STATUS_INVALID.getCode(), "券优惠金额超过订单金额");
        }
        long expireAtMs = Instant.now().toEpochMilli() + RESERVATION_EXPIRE_MS;
        if (coupon.reserve(requestId, expireAtMs)) {
            userCouponRepository.save(coupon);
        }
        return coupon;
    }

    @Override
    public UserCoupon bindCouponOrder(String requestId, Long orderId) {
        UserCoupon coupon = userCouponRepository.findByReservationRequestId(requestId);
        if (coupon == null) {
            throw new AppException(ResponseCode.COUPON_NOT_FOUND);
        }
        if (coupon.bindOrder(orderId)) {
            userCouponRepository.save(coupon);
        }
        return coupon;
    }

    @Override
    public UserCoupon releaseCouponReservation(String requestId, String reason) {
        UserCoupon coupon = userCouponRepository.findByReservationRequestId(requestId);
        if (coupon == null) {
            return null;
        }
        if (coupon.release(reason)) {
            userCouponRepository.save(coupon);
        }
        return coupon;
    }

    @Override
    public UserCoupon queryCouponReservation(String requestId) {
        return userCouponRepository.findByReservationRequestId(requestId);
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

    @Override
    public UserCoupon useCoupon(Long orderId, Long userCouponId) {
        UserCoupon coupon = userCouponRepository.findById(userCouponId);
        if (coupon == null) {
            return null;
        }
        if (coupon.use(orderId)) {
            userCouponRepository.save(coupon);
        }
        return coupon;
    }

    @Override
    public UserCoupon releaseCoupon(Long orderId, Long userCouponId, String reason) {
        UserCoupon coupon = userCouponRepository.findById(userCouponId);
        if (coupon == null) {
            return null;
        }
        if (coupon.release(reason)) {
            userCouponRepository.save(coupon);
        }
        return coupon;
    }

    @Override
    public UserCoupon restoreCoupon(String refundId, Long orderId, Long userCouponId, String reason) {
        UserCoupon coupon = userCouponRepository.findById(userCouponId);
        if (coupon == null) {
            return null;
        }
        // refundId 幂等：已恢复过则跳过
        if (coupon.getRestoreRefundId() != null && coupon.getRestoreRefundId().equals(refundId)) {
            return coupon;
        }
        if (coupon.restoreByRefund(refundId)) {
            userCouponRepository.save(coupon);
        }
        // 已过期保持 USED → 补发一张有效期 7 天同额券
        if (coupon.isUsed()) {
            return issueCompensationCoupon(coupon, refundId);
        }
        return coupon;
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

    private UserCoupon issueCompensationCoupon(UserCoupon original, String refundId) {
        CouponTemplate tpl = couponTemplateRepository.findById(original.getTemplateId());
        long nowMs = Instant.now().toEpochMilli();
        UserCoupon coupon = UserCoupon.builder()
                .templateId(original.getTemplateId()).userId(original.getUserId()).spuId(original.getSpuId())
                .discountAmountSnapshot(original.getDiscountAmountSnapshot())
                .status(Constants.CouponStatus.AVAILABLE)
                .receivedAt(Instant.now().getEpochSecond())
                .validFrom(nowMs).validUntil(nowMs + 7 * 24 * 3600 * 1000L)
                .restoreRefundId(refundId)
                .version(0L).createTime(Instant.now().getEpochSecond())
                .updateTime(Instant.now().getEpochSecond())
                .build();
        userCouponRepository.save(coupon);
        return coupon;
    }
}
