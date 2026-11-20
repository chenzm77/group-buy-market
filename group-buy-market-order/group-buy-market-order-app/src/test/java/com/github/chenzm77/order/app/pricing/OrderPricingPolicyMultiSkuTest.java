package com.github.chenzm77.order.app.pricing;

import com.github.chenzm77.order.api.v1_0_0.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.api.v1_0_0.dto.CreateOrderItemDTO;
import com.github.chenzm77.order.app.process.model.NormalizedOrderRequest;
import com.github.chenzm77.order.domain.acl.GoodsProvider;
import com.github.chenzm77.order.domain.acl.MarketingProvider;
import com.github.chenzm77.order.domain.pricing.PriceQuote;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.common.exception.AppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderPricingPolicyMultiSkuTest {

    @Mock private GoodsProvider goodsProvider;
    @Mock private MarketingProvider marketingProvider;
    private OrderPricingPolicy pricing;

    @BeforeEach
    void setUp() throws Exception {
        pricing = new OrderPricingPolicy();
        inject("goodsProvider", goodsProvider);
        inject("marketingProvider", marketingProvider);
    }

    @Test
    void groupBuy_requiresEverySkuToBeActivityItemAndAggregatesAmounts() {
        NormalizedOrderRequest request = groupRequest();
        when(goodsProvider.validateProduct(100L, 201L, 300L)).thenReturn(product(201L, 1000L, 800L, 3));
        when(goodsProvider.validateProduct(100L, 202L, 300L)).thenReturn(product(202L, 500L, 400L, 3));

        PriceQuote quote = pricing.quote(request, 1L);

        assertEquals(2, quote.getItems().size());
        assertEquals(Long.valueOf(3000L), quote.getGoodsOriginalAmount());
        assertEquals(Long.valueOf(2400L), quote.goodsDealAmount());
        assertEquals(Long.valueOf(600L), quote.getActivityDiscountAmount());
        assertEquals(Integer.valueOf(3), quote.getGroupSize());
    }

    @Test
    void groupBuy_rejectsSkuWithoutActivityItem() {
        NormalizedOrderRequest request = groupRequest();
        when(goodsProvider.validateProduct(100L, 201L, 300L)).thenReturn(product(201L, 1000L, null, 3));

        assertThrows(AppException.class, () -> pricing.quote(request, 1L));
        verify(goodsProvider, never()).validateProduct(100L, 202L, 300L);
    }

    @Test
    void groupBuy_rejectsInconsistentGroupSizeAcrossSkus() {
        NormalizedOrderRequest request = groupRequest();
        when(goodsProvider.validateProduct(100L, 201L, 300L)).thenReturn(product(201L, 1000L, 800L, 3));
        when(goodsProvider.validateProduct(100L, 202L, 300L)).thenReturn(product(202L, 500L, 400L, 4));

        assertThrows(AppException.class, () -> pricing.quote(request, 1L));
    }

    private NormalizedOrderRequest groupRequest() {
        CreateOrderCommandDTO command = CreateOrderCommandDTO.builder()
                .requestId("r1").spuId(100L).addressId(10L)
                .orderType(Constants.OrderType.GROUP_BUY).activityId(300L)
                .groupAction(Constants.GroupAction.OPEN_TEAM)
                .items(Arrays.asList(
                        CreateOrderItemDTO.builder().skuId(201L).quantity(2).build(),
                        CreateOrderItemDTO.builder().skuId(202L).quantity(2).build()))
                .build();
        return NormalizedOrderRequest.normalize(command, 1L);
    }

    private GoodsProvider.ProductInfo product(Long skuId, Long original, Long activityPrice, Integer groupSize) {
        return GoodsProvider.ProductInfo.builder()
                .spuId(100L).skuId(skuId).skuPrice(original).activityItemPrice(activityPrice)
                .spuOnShelf(true).activityValid(true).groupSize(groupSize).build();
    }

    private void inject(String fieldName, Object value) throws Exception {
        java.lang.reflect.Field field = OrderPricingPolicy.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(pricing, value);
    }
}
