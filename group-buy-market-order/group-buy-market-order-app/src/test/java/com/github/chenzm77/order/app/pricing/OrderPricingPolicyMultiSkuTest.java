package com.github.chenzm77.order.app.pricing;

import com.github.chenzm77.order.api.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.api.dto.CreateOrderItemDTO;
import com.github.chenzm77.order.app.process.model.NormalizedOrderRequest;
import com.github.chenzm77.order.app.acl.GoodsProvider;
import com.github.chenzm77.order.app.acl.MarketingProvider;
import com.github.chenzm77.order.domain.order.model.valueobject.PriceQuote;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.common.exception.AppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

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
        when(goodsProvider.queryOrderProduct(100L, List.of(201L, 202L), 300L)).thenReturn(
                new GoodsProvider.OrderProduct(Map.of(201L, new GoodsProvider.SkuPrice(1000L, 800L, "商品", "image", "颜色：红"),
                        202L, new GoodsProvider.SkuPrice(500L, 400L, "商品", "image", "颜色：红")), 3));

        PriceQuote quote = pricing.quote(request, 1L);

        assertEquals(2, quote.getItems().size());
        assertEquals(Long.valueOf(3000L), quote.getGoodsOriginalAmount());
        assertEquals(Long.valueOf(2400L), quote.goodsDealAmount());
        assertEquals(Long.valueOf(600L), quote.getActivityDiscountAmount());
        assertEquals(Integer.valueOf(3), quote.getGroupSize());
        verify(goodsProvider).queryOrderProduct(100L, List.of(201L, 202L), 300L);
        verifyNoMoreInteractions(goodsProvider);
    }

    @Test
    void groupBuy_rejectsSkuWithoutActivityItem() {
        NormalizedOrderRequest request = groupRequest();
        when(goodsProvider.queryOrderProduct(100L, List.of(201L, 202L), 300L)).thenReturn(
                new GoodsProvider.OrderProduct(Map.of(201L, new GoodsProvider.SkuPrice(1000L, null, "商品", "image", "颜色：红"),
                        202L, new GoodsProvider.SkuPrice(500L, 400L, "商品", "image", "颜色：红")), 3));

        assertThrows(AppException.class, () -> pricing.quote(request, 1L));
        verifyNoInteractions(marketingProvider);
    }

    @Test
    void groupBuy_rejectsInvalidGroupSize() {
        NormalizedOrderRequest request = groupRequest();
        when(goodsProvider.queryOrderProduct(100L, List.of(201L, 202L), 300L)).thenReturn(
                new GoodsProvider.OrderProduct(Map.of(201L, new GoodsProvider.SkuPrice(1000L, 800L, "商品", "image", "颜色：红"),
                        202L, new GoodsProvider.SkuPrice(500L, 400L, "商品", "image", "颜色：红")), 1));

        assertThrows(AppException.class, () -> pricing.quote(request, 1L));
    }

    private NormalizedOrderRequest groupRequest() {
        CreateOrderCommandDTO command = CreateOrderCommandDTO.builder()
                .requestId("r1").spuId(100L).addressId(10L)
                .orderType(Constants.OrderType.GROUP_BUY).activityId(300L)
                .groupAction(Constants.GroupAction.OPEN_TEAM)
                .items(List.of(
                        CreateOrderItemDTO.builder().skuId(201L).quantity(2).build(),
                        CreateOrderItemDTO.builder().skuId(202L).quantity(2).build()))
                .build();
        return NormalizedOrderRequest.normalize(command, 1L);
    }

    private void inject(String fieldName, Object value) throws Exception {
        java.lang.reflect.Field field = OrderPricingPolicy.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(pricing, value);
    }
}
