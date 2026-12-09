package com.github.chenzm77.marketing.app.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.marketing.api.dto.*;
import com.github.chenzm77.marketing.app.port.HomepageWheelCache;
import com.github.chenzm77.marketing.domain.coupon.model.aggregate.CouponTemplate;
import com.github.chenzm77.marketing.domain.coupon.repository.CouponTemplateRepository;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.*;
import com.github.chenzm77.marketing.domain.lottery.repository.*;
import com.github.chenzm77.marketing.domain.lottery.service.LotteryDrawService;
import com.github.chenzm77.marketing.types.common.Constants;
import com.github.chenzm77.marketing.types.enums.ResponseCode;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class LotteryApplicationService {
    public record HomepageChanged() {}

    private final LotteryActivityRepository activities;
    private final LotteryPrizeRepository prizes;
    private final CouponTemplateRepository templates;
    private final LotteryDrawService draws;
    private final HomepageWheelCache homepage;
    private final ApplicationEventPublisher events;

    public HomepageWheelDTO getHomepageWheel() {
        return homepage.current();
    }

    public int getRemainingDraws(LotteryActivityIdDTO request, long userId) {
        return draws.remaining(activityId(request), userId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DrawResponseDTO draw(DrawRequestDTO request) {
        if (request == null || request.getLotteryActivityId() == null || request.getUserId() == null) {
            throw invalid("缺少活动或登录身份");
        }
        DrawRecord record = draws.draw(
                request.getRequestId(), request.getUserId(), request.getLotteryActivityId());
        return DrawResponseDTO.builder().drawId(record.getDrawId()).result(record.getResult())
                .prizeId(record.getPrizeId())
                .prizeType(Constants.DrawResult.HIT.equals(record.getResult())
                        ? Constants.LotteryPrizeType.COUPON : Constants.LotteryPrizeType.NONE)
                .userCouponId(record.getUserCouponId()).build();
    }

    @Transactional
    public long createCouponTemplate(CreateCouponTemplateDTO request) {
        if (request == null || !positive(request.getSpuId()) || !positive(request.getDiscountAmount())
                || !positive(request.getIssueTotal()) || !positive(request.getPerUserLimit())) {
            throw invalid("商品、面额、发行量和每人限领数必须为正数");
        }
        long now = Instant.now().getEpochSecond();
        if (Constants.EffectiveType.FIXED_RANGE.equals(request.getEffectiveType())) {
            if (request.getValidFrom() == null || request.getValidFrom() < 0 || request.getValidUntil() == null
                    || request.getValidFrom() >= request.getValidUntil() || request.getValidUntil() <= now
                    || request.getValidUntil() > Long.MAX_VALUE / 1000 || request.getValidDurationSeconds() != null) {
                throw invalid("固定有效期需要起止时间");
            }
        } else if (!Constants.EffectiveType.AFTER_RECEIVE.equals(request.getEffectiveType())
                || !positive(request.getValidDurationSeconds()) || request.getValidDurationSeconds() > Integer.MAX_VALUE
                || request.getValidFrom() != null || request.getValidUntil() != null) {
            throw invalid("领取后生效的券需要有效时长（秒）");
        }
        CouponTemplate template = CouponTemplate.builder().spuId(request.getSpuId())
                .discountAmount(request.getDiscountAmount()).issueTotal(request.getIssueTotal()).issuedCount(0L)
                .perUserLimit(request.getPerUserLimit()).effectiveType(request.getEffectiveType())
                .validFrom(request.getValidFrom()).validUntil(request.getValidUntil())
                .validDurationSeconds(request.getValidDurationSeconds()).status(Constants.CouponTemplateStatus.ACTIVE)
                .version(0L).createTime(now).updateTime(now).build();
        templates.save(template);
        return template.getTemplateId();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public long createLotteryActivity(CreateLotteryActivityDTO request) {
        long now = Instant.now().getEpochSecond();
        if (request == null || !fits(request.getName(), 255) || request.getStartTime() == null
                || request.getEndTime() == null || request.getEndTime() < now
                || request.getEndTime() < request.getStartTime() || request.getStartTime() < 0
                || !positive(request.getDailyDrawLimit()) || !positive(request.getTotalDrawLimit())
                || request.getPrizes() == null || request.getPrizes().isEmpty()) {
            throw invalid("转盘名称、排期、抽奖次数或奖项无效");
        }
        int missCount = 0;
        for (CreateLotteryActivityDTO.Prize prize : request.getPrizes()) {
            validatePrize(prize);
            if (Constants.LotteryPrizeType.NONE.equals(prize.getPrizeType())) missCount++;
        }
        if (missCount != 1) throw invalid("转盘需要一个谢谢参与格");
        // 配置行串行化首页排期，活动、奖项和待清缓存的版本一起提交。
        activities.markHomepageChanged();
        if (activities.overlapsPublished(request.getStartTime(), request.getEndTime())) {
            throw invalid("首页已有时间重叠的转盘");
        }
        LotteryActivity activity = LotteryActivity.builder().name(request.getName()).startTime(request.getStartTime())
                .endTime(request.getEndTime()).dailyDrawLimit(request.getDailyDrawLimit())
                .totalDrawLimit(request.getTotalDrawLimit()).status(Constants.LotteryActivityStatus.ACTIVE)
                .version(0L).createTime(now).updateTime(now).build();
        activities.save(activity);
        int displayOrder = 0;
        for (CreateLotteryActivityDTO.Prize input : request.getPrizes()) {
            long stock = input.getStock() == null ? 0 : input.getStock();
            prizes.save(LotteryPrize.builder().activityId(activity.getActivityId()).displayOrder(displayOrder++)
                    .label(input.getLabel()).prizeType(input.getPrizeType()).prizeRefId(input.getTemplateId())
                    .weight(input.getWeight()).totalStock(stock).availableStock(stock).status("ACTIVE").version(0L).build());
        }
        events.publishEvent(new HomepageChanged());
        return activity.getActivityId();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void stopLotteryActivity(LotteryActivityIdDTO request) {
        long id = activityId(request);
        activities.markHomepageChanged();
        LotteryActivity activity = activities.findById(id);
        if (activity == null) throw invalid("活动不存在");
        activity.setStatus(Constants.LotteryActivityStatus.STOPPED);
        activity.setUpdateTime(Instant.now().getEpochSecond());
        activity.setVersion(activity.getVersion() + 1);
        activities.save(activity);
        events.publishEvent(new HomepageChanged());
    }

    private void validatePrize(CreateLotteryActivityDTO.Prize prize) {
        if (prize == null || !fits(prize.getLabel(), 128) || !positive(prize.getWeight())) {
            throw invalid("奖项需要展示名称和正数权重");
        }
        if (Constants.LotteryPrizeType.NONE.equals(prize.getPrizeType())) {
            if (prize.getTemplateId() != null || (prize.getStock() != null && prize.getStock() != 0)) {
                throw invalid("谢谢参与格无需券模板和库存");
            }
            return;
        }
        if (!Constants.LotteryPrizeType.COUPON.equals(prize.getPrizeType())
                || !positive(prize.getTemplateId()) || !positive(prize.getStock())) {
            throw invalid("券奖项需要模板和库存");
        }
        CouponTemplate template = templates.findById(prize.getTemplateId());
        if (template == null || !template.isActive()) throw invalid("奖项引用的券模板不可用");
    }

    private long activityId(LotteryActivityIdDTO request) {
        if (request == null || !positive(request.getLotteryActivityId())) throw invalid("缺少活动 ID");
        return request.getLotteryActivityId();
    }

    private boolean fits(String text, int limit) {
        return text != null && !text.isBlank() && text.length() <= limit;
    }

    private boolean positive(Number value) {
        return value != null && value.longValue() > 0;
    }

    private AppException invalid(String message) {
        ResponseCode code = ResponseCode.INVALID_PARAMETER;
        return new AppException(code.getCode(), message, code.getCategory());
    }
}
