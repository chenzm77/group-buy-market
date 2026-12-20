package com.github.chenzm77.search.app.service;

import java.util.concurrent.CompletableFuture;
import com.github.chenzm77.search.api.dto.ProductItemDTO;
import com.github.chenzm77.search.app.acl.CouponPriceVO;
import com.github.chenzm77.search.app.acl.MarketingPriceProvider;
import com.github.chenzm77.search.domain.index.model.aggregate.PricePeriod;
import com.github.chenzm77.search.domain.index.model.aggregate.SpuIndexDoc;
import com.github.chenzm77.search.domain.index.repository.SpuIndexRepository.SearchResult;
import com.github.chenzm77.search.domain.product.model.vo.ProductIndexVO.ActivityIndex;
import com.github.chenzm77.search.domain.service.SearchDomainService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SearchActivityPriceTest {
    private final SearchApplicationService app = new SearchApplicationService();
    private final MarketingPriceProvider marketing = mock(MarketingPriceProvider.class);

    @Test
    void oneIndexedScheduleCoversBothActivitiesAndOrdinaryPricesBetweenThem() {
        var morning = activity(1, 10, 20, 7900L);
        var evening = activity(2, 30, 40, null);
        var periods = PricePeriod.fromSchedule(5900L, List.of(evening, morning));
        assertEquals(List.of(new PricePeriod(0, 9, null, 5900L), new PricePeriod(10, 20, 1L, 7900L),
                new PricePeriod(21, 29, null, 5900L), new PricePeriod(30, 40, 2L, null),
                new PricePeriod(41, Long.MAX_VALUE, null, 5900L)), periods);
        for (long time : new long[]{0, 9, 10, 20, 21, 29, 30, 40, 41, Long.MAX_VALUE}) {
            assertEquals(1L, periods.stream().filter(period -> period.contains(time)).count());
        }
    }

    @Test
    void listingUsesThePeriodAtTheExactTimePassedToTheSearchQuery() {
        supplyResultsAtQueryTime();
        List<ProductItemDTO> items = app.searchProducts(null, null).join().getItems();
        assertEquals(5900L, items.get(0).getMinPrice());
        assertEquals(7900L, items.get(0).getDisplayPrice());
        assertEquals(7900L, items.get(0).getSortPrice());
        assertEquals("GROUP", items.get(0).getDisplayPriceType());
        assertEquals(1, items.get(0).getActivityStatus());
        assertEquals(5900L, items.get(1).getDisplayPrice());
        assertNull(items.get(1).getActivityMinPrice());
        assertEquals(0, items.get(1).getActivityStatus());
        verifyNoInteractions(marketing);
    }

    @Test
    void couponPriceAndMarketingFallbackRespectTheSelectedPeriod() {
        supplyResultsAtQueryTime();
        when(marketing.batchQueryBestPriceAsync(eq(7L), anyList(), anyMap(), anyMap()))
                .thenReturn(CompletableFuture.completedFuture(Map.of(1L, CouponPriceVO.builder().couponAvailable(true)
                        .normalCouponPrice(5400L).groupCouponPrice(7400L).build())))
                .thenThrow(new IllegalStateException("unavailable"));
        List<ProductItemDTO> prices = app.searchProducts(null, 7L).join().getItems();
        assertEquals(7400L, prices.getFirst().getDisplayPrice());
        assertEquals("GROUP_COUPON", prices.getFirst().getDisplayPriceType());
        assertEquals(7900L, prices.getFirst().getSortPrice());
        assertEquals(5900L, prices.getLast().getDisplayPrice());
        var fallback = app.searchProducts(null, 7L).join().getItems().getFirst();
        assertEquals(7900L, fallback.getDisplayPrice());
        assertEquals("GROUP", fallback.getDisplayPriceType());
        assertTrue(fallback.getCouponPriceUnavailable());
    }

    private void supplyResultsAtQueryTime() {
        SearchDomainService domain = mock(SearchDomainService.class);
        ReflectionTestUtils.setField(app, "searchDomainService", domain);
        ReflectionTestUtils.setField(app, "marketingPriceProvider", marketing);
        when(domain.searchAsync(isNull(), isNull(), isNull(), anyLong())).thenAnswer(invocation -> {
            long time = invocation.getArgument(3);
            var running = SpuIndexDoc.builder().spuId(1L).minPrice(5900L)
                    .pricePeriods(PricePeriod.fromSchedule(5900L, List.of(activity(1, time - 5, time, 7900L)))).build();
            var upcoming = SpuIndexDoc.builder().spuId(2L).minPrice(5900L)
                    .pricePeriods(PricePeriod.fromSchedule(5900L, List.of(activity(2, time + 1, time + 5, 3900L)))).build();
            return CompletableFuture.completedFuture(new SearchResult(List.of(running, upcoming), 2, 1, 1));
        });
    }

    private ActivityIndex activity(long id, long start, long end, Long price) {
        return ActivityIndex.builder().activityId(id).startTime(start).endTime(end).minPrice(price).build();
    }
}
