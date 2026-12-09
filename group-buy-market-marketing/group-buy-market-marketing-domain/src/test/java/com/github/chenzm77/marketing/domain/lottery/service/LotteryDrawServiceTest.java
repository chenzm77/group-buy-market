package com.github.chenzm77.marketing.domain.lottery.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.marketing.domain.coupon.model.aggregate.CouponTemplate;
import com.github.chenzm77.marketing.domain.coupon.model.aggregate.UserCoupon;
import com.github.chenzm77.marketing.domain.coupon.repository.CouponTemplateRepository;
import com.github.chenzm77.marketing.domain.coupon.repository.UserCouponRepository;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.*;
import com.github.chenzm77.marketing.domain.lottery.repository.*;
import java.util.List;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LotteryDrawServiceTest {
    private final LotteryActivityRepository activities = mock(LotteryActivityRepository.class);
    private final LotteryPrizeRepository prizes = mock(LotteryPrizeRepository.class);
    private final DrawRecordRepository draws = mock(DrawRecordRepository.class);
    private final CouponTemplateRepository templates = mock(CouponTemplateRepository.class);
    private final UserCouponRepository coupons = mock(UserCouponRepository.class);
    private final RandomGenerator random = mock(RandomGenerator.class);
    private final LotteryDrawService service = new LotteryDrawService(activities, prizes, draws, templates, coupons, random);
    private final LotteryActivity activity = LotteryActivity.builder().activityId(8L).status("ACTIVE")
            .startTime(0L).endTime(Long.MAX_VALUE).dailyDrawLimit(1).totalDrawLimit(3).build();

    private CouponTemplate arrangeCouponDraw() {
        var prize = LotteryPrize.builder().prizeId(10L).prizeRefId(5L).prizeType("COUPON")
                .weight(2).availableStock(3L).build();
        var miss = LotteryPrize.builder().prizeId(11L).prizeType("NONE").weight(1).build();
        var template = CouponTemplate.builder().templateId(5L).spuId(17L).discountAmount(200L)
                .status("ACTIVE").effectiveType("AFTER_RECEIVE").validDurationSeconds(60L)
                .issueTotal(9L).issuedCount(1L).perUserLimit(1L).build();
        when(activities.findForDraw(8L)).thenReturn(activity);
        when(draws.consumeDraw(eq(activity), eq(9L), any())).thenReturn(true);
        when(prizes.findByActivityId(8L)).thenReturn(List.of(prize, miss));
        when(templates.findForIssue(5L)).thenReturn(template);
        return template;
    }

    @Test
    void hitLinksTheIssuedCouponToTheWinningSlot() {
        arrangeCouponDraw();
        when(prizes.casDeductStock(10L)).thenReturn(1);
        when(templates.incrIssuedCount(5L)).thenReturn(1);
        doAnswer(call -> { call.<UserCoupon>getArgument(0).setUserCouponId(67L); return null; })
                .when(coupons).save(any());
        DrawRecord result = service.draw("first", 9, 8);
        assertEquals("HIT", result.getResult());
        assertEquals(10L, result.getPrizeId());
        assertEquals(67L, result.getUserCouponId());
        verify(draws).save(result);
    }

    @Test
    void reachingTemplateLimitLandsOnTheDisplayedMissSlotWithoutUsingStock() {
        arrangeCouponDraw();
        when(coupons.countByUserAndTemplate(9L, 5L)).thenReturn(1);
        DrawRecord result = service.draw("first", 9, 8);
        assertEquals("NONE", result.getResult());
        assertEquals(11L, result.getPrizeId());
        verify(prizes, never()).casDeductStock(anyLong());
        verify(coupons, never()).save(any());
    }

    @Test
    void exhaustedStockAlsoLandsOnTheMissSlot() {
        arrangeCouponDraw();
        when(prizes.casDeductStock(10L)).thenReturn(0);
        assertEquals(11L, service.draw("first", 9, 8).getPrizeId());
        verify(templates, never()).incrIssuedCount(anyLong());
    }

    @Test
    void unexpectedIssuanceFailureDoesNotRecordAResult() {
        arrangeCouponDraw();
        when(prizes.casDeductStock(10L)).thenReturn(1);
        when(templates.incrIssuedCount(5L)).thenReturn(0);
        assertThrows(AppException.class, () -> service.draw("first", 9, 8));
        verify(draws, never()).save(any());
    }

    @Test
    void replayAfterStopReturnsTheOriginalDrawWithoutConsumingAnotherAttempt() {
        activity.setStatus("STOPPED");
        when(activities.findForDraw(8L)).thenReturn(activity);
        DrawRecord original = new DrawRecord();
        when(draws.findByRequestId(8, 9, "first")).thenReturn(original);
        assertSame(original, service.draw("first", 9, 8));
        verify(draws, never()).consumeDraw(any(), anyLong(), any());
        verifyNoInteractions(prizes, coupons);
    }

    @Test
    void fixedValidityUsesTheTemplateWindowEvenWhenDrawnBeforeItStarts() {
        CouponTemplate template = arrangeCouponDraw();
        template.setEffectiveType("FIXED_RANGE");
        template.setValidFrom(10L);
        template.setValidUntil(20L);
        assertTrue(template.canIssueAt(5000L));
        UserCoupon issued = template.issueTo(9L, 5000L);
        assertEquals(10000L, issued.getValidFrom());
        assertEquals(20000L, issued.getValidUntil());
        assertFalse(template.canIssueAt(20000L));
    }
}
