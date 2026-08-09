package com.github.chenzm77.order.app.service;

import com.github.chenzm77.order.api.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.domain.acl.GoodsProvider;
import com.github.chenzm77.order.domain.acl.MarketingProvider;
import com.github.chenzm77.order.domain.pricing.PriceChangedException;
import com.github.chenzm77.order.domain.pricing.PriceQuote;
import com.github.chenzm77.order.types.common.Constants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * v2.1 阶段 5-A：权威计价单测。
 * 覆盖普通价/拼团价/普通+券/拼团+券四种组合、数量、零元边界、溢出、PRICE_CHANGED。
 */
@ExtendWith(MockitoExtension.class)
class OrderPricingServiceTest {

    @Mock private GoodsProvider goodsProvider;
    @Mock private MarketingProvider marketingProvider;

    private OrderPricingService pricingService;

    @BeforeEach
    void setUp() throws Exception {
        pricingService = new OrderPricingService();
        inject(pricingService, "goodsProvider", goodsProvider);
        inject(pricingService, "marketingProvider", marketingProvider);
    }

    private void inject(Object target, String fieldName, Object value) throws Exception {
        java.lang.reflect.Field f = OrderPricingService.class.getDeclaredField(fieldName);
        f.setAccessible(true);
        f.set(target, value);
    }

    private CreateOrderCommandDTO request(String orderType, Long activityId, Long userCouponId, Integer quantity) {
        return CreateOrderCommandDTO.builder()
                .spuId(100L).skuId(200L).activityId(activityId)
                .quantity(quantity).orderType(orderType).userCouponId(userCouponId)
                .build();
    }

    /** 普通价：originalUnitPrice = dealUnitPrice = skuPrice */
    @Test
    void normalPrice_noCoupon() {
        when(goodsProvider.validateProduct(100L, 200L, null)).thenReturn(
                GoodsProvider.ProductInfo.builder().spuId(100L).skuId(200L).skuPrice(1000L)
                        .spuOnShelf(true).activityValid(true).build());

        PriceQuote q = pricingService.quote(request(Constants.OrderType.NORMAL, null, null, 3), 1L);

        assertEquals(Long.valueOf(1000L), q.getOriginalUnitPrice());
        assertEquals(Long.valueOf(1000L), q.getDealUnitPrice());
        assertEquals(Long.valueOf(3000L), q.getGoodsOriginalAmount());
        assertEquals(Long.valueOf(0L), q.getActivityDiscountAmount());
        assertEquals(Long.valueOf(0L), q.getCouponDiscountAmount());
        assertEquals(Long.valueOf(3000L), q.getPayableAmount());
        assertEquals(Constants.PriceRuleVersion.V1, q.getPriceRuleVersion());
        verify(marketingProvider, never()).previewCoupon(anyLong(), anyLong(), anyLong(), anyLong());
    }

    /** 拼团价：dealUnitPrice = 活动价，activityDiscount > 0 */
    @Test
    void groupPrice_noCoupon() {
        when(goodsProvider.validateProduct(100L, 200L, 300L)).thenReturn(
                GoodsProvider.ProductInfo.builder().spuId(100L).skuId(200L).skuPrice(1000L).activityItemPrice(800L)
                        .spuOnShelf(true).activityValid(true).groupSize(3).build());

        PriceQuote q = pricingService.quote(
                request(Constants.OrderType.GROUP_BUY, 300L, null, 2), 1L);

        assertEquals(Long.valueOf(1000L), q.getOriginalUnitPrice());
        assertEquals(Long.valueOf(800L), q.getDealUnitPrice());
        assertEquals(Long.valueOf(2000L), q.getGoodsOriginalAmount());
        assertEquals(Long.valueOf(400L), q.getActivityDiscountAmount());
        assertEquals(Long.valueOf(1600L), q.getPayableAmount());
        assertEquals(Integer.valueOf(3), q.getGroupSize());
    }

    /** 普通 + 券：couponDiscount 直减 */
    @Test
    void normalPrice_withCoupon() {
        when(goodsProvider.validateProduct(100L, 200L, null)).thenReturn(
                GoodsProvider.ProductInfo.builder().spuId(100L).skuId(200L).skuPrice(1000L)
                        .spuOnShelf(true).activityValid(true).build());
        when(marketingProvider.previewCoupon(1L, 5L, 100L, 1000L)).thenReturn(200L);

        PriceQuote q = pricingService.quote(
                request(Constants.OrderType.NORMAL, null, 5L, 1), 1L);

        assertEquals(Long.valueOf(200L), q.getCouponDiscountAmount());
        assertEquals(Long.valueOf(800L), q.getPayableAmount());
    }

    /** 拼团 + 券：活动价基础上再直减券，且不超最低 0 */
    @Test
    void groupPrice_withCoupon() {
        when(goodsProvider.validateProduct(100L, 200L, 300L)).thenReturn(
                GoodsProvider.ProductInfo.builder().spuId(100L).skuId(200L).skuPrice(1000L).activityItemPrice(800L)
                        .spuOnShelf(true).activityValid(true).build());
        when(marketingProvider.previewCoupon(1L, 5L, 100L, 1600L)).thenReturn(500L);

        PriceQuote q = pricingService.quote(
                request(Constants.OrderType.GROUP_BUY, 300L, 5L, 2), 1L);

        assertEquals(Long.valueOf(1600L), q.goodsDealAmount());
        assertEquals(Long.valueOf(500L), q.getCouponDiscountAmount());
        assertEquals(Long.valueOf(1100L), q.getPayableAmount());
    }

    /** 零元边界：券优惠 = 商品金额 → payable = 0 */
    @Test
    void couponEqualsGoodsAmount_zeroPay() {
        when(goodsProvider.validateProduct(100L, 200L, null)).thenReturn(
                GoodsProvider.ProductInfo.builder().spuId(100L).skuId(200L).skuPrice(1000L)
                        .spuOnShelf(true).activityValid(true).build());
        when(marketingProvider.previewCoupon(1L, 5L, 100L, 1000L)).thenReturn(1000L);

        PriceQuote q = pricingService.quote(
                request(Constants.OrderType.NORMAL, null, 5L, 1), 1L);

        assertEquals(Long.valueOf(0L), q.getPayableAmount());
    }

    /** 零元下限：券优惠超过商品金额 → payable 仍为 0（max(0, ...)） */
    @Test
    void couponExceedsGoodsAmount_clampsToZero() {
        when(goodsProvider.validateProduct(100L, 200L, null)).thenReturn(
                GoodsProvider.ProductInfo.builder().spuId(100L).skuId(200L).skuPrice(1000L)
                        .spuOnShelf(true).activityValid(true).build());
        when(marketingProvider.previewCoupon(1L, 5L, 100L, 1000L)).thenReturn(1500L);

        PriceQuote q = pricingService.quote(
                request(Constants.OrderType.NORMAL, null, 5L, 1), 1L);

        assertEquals(Long.valueOf(0L), q.getPayableAmount());
    }

    /** 数量：金额 = 单价 * 数量 */
    @Test
    void quantityScalesAmount() {
        when(goodsProvider.validateProduct(100L, 200L, null)).thenReturn(
                GoodsProvider.ProductInfo.builder().spuId(100L).skuId(200L).skuPrice(150L)
                        .spuOnShelf(true).activityValid(true).build());

        PriceQuote q = pricingService.quote(
                request(Constants.OrderType.NORMAL, null, null, 7), 1L);

        assertEquals(Long.valueOf(1050L), q.getGoodsOriginalAmount());
        assertEquals(Long.valueOf(1050L), q.getPayableAmount());
    }

    /** 溢出：Math.multiplyExact 在金额溢出时抛 ArithmeticException */
    @Test
    void overflow_throwsArithmeticException() {
        when(goodsProvider.validateProduct(100L, 200L, null)).thenReturn(
                GoodsProvider.ProductInfo.builder().spuId(100L).skuId(200L).skuPrice(Long.MAX_VALUE)
                        .spuOnShelf(true).activityValid(true).build());

        assertThrows(ArithmeticException.class, () -> pricingService.quote(
                request(Constants.OrderType.NORMAL, null, null, 2), 1L));
    }

    /** PRICE_CHANGED：expectedPayableAmount 与服务端权威报价不一致 */
    @Test
    void priceChanged_throwsWithLatestQuote() {
        when(goodsProvider.validateProduct(100L, 200L, null)).thenReturn(
                GoodsProvider.ProductInfo.builder().spuId(100L).skuId(200L).skuPrice(1000L)
                        .spuOnShelf(true).activityValid(true).build());

        PriceQuote q = pricingService.quote(request(Constants.OrderType.NORMAL, null, null, 1), 1L);
        PriceChangedException ex = assertThrows(PriceChangedException.class,
                () -> pricingService.assertPriceUnchanged(q, 999L));

        assertEquals("PRICE_CHANGED", ex.getCode());
        assertEquals(Long.valueOf(1000L), ex.getLatestQuote().getPayableAmount());
    }

    /** expectedPayableAmount 为空：不校验，视为允许 */
    @Test
    void priceChanged_nullExpected_noThrow() {
        when(goodsProvider.validateProduct(100L, 200L, null)).thenReturn(
                GoodsProvider.ProductInfo.builder().spuId(100L).skuId(200L).skuPrice(1000L)
                        .spuOnShelf(true).activityValid(true).build());

        PriceQuote q = pricingService.quote(request(Constants.OrderType.NORMAL, null, null, 1), 1L);
        assertDoesNotThrow(() -> pricingService.assertPriceUnchanged(q, null));
    }
}
