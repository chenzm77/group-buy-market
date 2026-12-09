package com.github.chenzm77.marketing.app.service;

import com.github.chenzm77.marketing.api.dto.DrawRequestDTO;
import com.github.chenzm77.marketing.api.dto.DrawResponseDTO;
import com.github.chenzm77.marketing.domain.lottery.model.aggregate.DrawRecord;
import com.github.chenzm77.marketing.domain.lottery.service.LotteryDrawService;
import com.github.chenzm77.marketing.types.common.Constants;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.mock;
import com.github.chenzm77.marketing.app.port.HomepageWheelCache;
import com.github.chenzm77.marketing.domain.lottery.repository.LotteryActivityRepository;
import static org.mockito.Mockito.when;

class MarketingApplicationServiceTest {
    @Test
    void hitResultIsExposedAsCouponPrizeType() {
        LotteryDrawService domain = mock(LotteryDrawService.class);
        LotteryApplicationService service = new LotteryApplicationService(null, null, null, domain, null, null);
        when(domain.draw("req-1", 1L, 2L)).thenReturn(DrawRecord.builder()
                .drawId(3L).result(Constants.DrawResult.HIT).prizeId(4L).userCouponId(5L).build());

        DrawResponseDTO result = service.draw(DrawRequestDTO.builder()
                .requestId("req-1").userId(1L).lotteryActivityId(2L).build());

        assertEquals(Constants.LotteryPrizeType.COUPON, result.getPrizeType());
    }

    @Test
    void failureToInvalidateLeavesTheRevisionPendingUntilTheNextFlush() {
        var activities = mock(LotteryActivityRepository.class);
        var homepage = mock(HomepageWheelCache.class);
        when(activities.pendingHomepageRevision()).thenReturn(7L);
        doThrow(new IllegalStateException("Redis unavailable")).doNothing().when(homepage).invalidate();
        var invalidation = new HomepageWheelInvalidation(activities, homepage);
        invalidation.flush();
        verify(activities, never()).acknowledgeInvalidation(7);
        invalidation.flush();
        verify(activities).acknowledgeInvalidation(7);
    }
}
