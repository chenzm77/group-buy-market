package com.github.chenzm77.marketing.trigger.rpc;

import com.github.chenzm77.marketing.domain.lottery.model.aggregate.DrawRecord;
import com.github.chenzm77.marketing.types.common.Constants;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MarketingRpcAssemblerTest {
    @Test
    void drawResponseKeepsTheDerivedPrizeTypeAtTheRpcBoundary() {
        var hit = MarketingRpcAssembler.toDrawResponse(DrawRecord.builder().drawId(1L)
                .result(Constants.DrawResult.HIT).prizeId(2L).userCouponId(3L).build());
        assertEquals(Constants.LotteryPrizeType.COUPON, hit.getPrizeType());
        assertEquals(3L, hit.getUserCouponId());
        var miss = MarketingRpcAssembler.toDrawResponse(DrawRecord.builder()
                .result(Constants.DrawResult.NONE).build());
        assertEquals(Constants.LotteryPrizeType.NONE, miss.getPrizeType());
    }
}
