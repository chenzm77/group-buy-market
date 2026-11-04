package com.github.chenzm77.marketing.app.service;

import com.github.chenzm77.marketing.domain.lottery.model.aggregate.DrawRecord;
import com.github.chenzm77.marketing.domain.service.MarketingDomainService;
import com.github.chenzm77.marketing.types.common.Constants;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MarketingApplicationServiceTest {
    @Test
    void drawReturnsTheDomainResult() {
        MarketingDomainService domain = mock(MarketingDomainService.class);
        MarketingApplicationService service = new MarketingApplicationService();
        ReflectionTestUtils.setField(service, "marketingDomainService", domain);
        when(domain.draw("req-1", 1L, 2L)).thenReturn(DrawRecord.builder()
                .drawId(3L).result(Constants.DrawResult.HIT).prizeId(4L).userCouponId(5L).build());

        DrawRecord result = service.draw("req-1", 1L, 2L);

        assertEquals(Constants.DrawResult.HIT, result.getResult());
        assertEquals(5L, result.getUserCouponId());
    }
}
