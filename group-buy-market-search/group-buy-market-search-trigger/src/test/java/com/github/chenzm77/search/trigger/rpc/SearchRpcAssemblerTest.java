package com.github.chenzm77.search.trigger.rpc;

import com.github.chenzm77.search.api.dto.ProductSearchRequestDTO;
import com.github.chenzm77.search.app.model.result.ProductSearchItem;
import com.github.chenzm77.search.app.model.result.ProductSearchResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SearchRpcAssemblerTest {
    @Test
    void nullQueryAndExplicitPagingKeepTheirOriginalMeaning() {
        assertNull(SearchRpcAssembler.toQuery(null));
        var query = SearchRpcAssembler.toQuery(new ProductSearchRequestDTO("鞋", "PRICE_ASC", 2));
        assertEquals("鞋", query.getKeyword());
        assertEquals("PRICE_ASC", query.getQueryType());
        assertEquals(2, query.getPage());
    }

    @Test
    void personalizedPriceAndDegradationFlagsAreIncludedInTheRpcResponse() {
        var item = ProductSearchItem.builder().spuId(1L).spuName("鞋").mainImage("image")
                .minPrice(100L).activityMinPrice(90L).sortPrice(90L).sales(20L).activityStatus(1)
                .couponMinPrice(80L).groupCouponMinPrice(70L).displayPrice(70L)
                .displayPriceType("GROUP_COUPON").bestCouponDiscount(20L)
                .couponAvailable(true).couponPriceUnavailable(false).build();
        var response = SearchRpcAssembler.toResponse(ProductSearchResult.builder()
                .items(List.of(item)).total(21).totalPages(3).currentPage(2).build());
        var dto = response.getItems().get(0);
        assertEquals(21, response.getTotal());
        assertEquals(3, response.getTotalPages());
        assertEquals(2, response.getCurrentPage());
        assertEquals(1L, dto.getSpuId());
        assertEquals(100L, dto.getMinPrice());
        assertEquals(90L, dto.getActivityMinPrice());
        assertEquals(80L, dto.getCouponMinPrice());
        assertEquals(70L, dto.getGroupCouponMinPrice());
        assertEquals(70L, dto.getDisplayPrice());
        assertEquals("GROUP_COUPON", dto.getDisplayPriceType());
        assertEquals(20L, dto.getBestCouponDiscount());
        assertTrue(dto.getCouponAvailable());
        assertFalse(dto.getCouponPriceUnavailable());
    }
}
