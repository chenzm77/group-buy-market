package com.github.chenzm77.goods.domain.service;

import com.github.chenzm77.goods.domain.acl.GroupBuyActivityStatsProvider;
import com.github.chenzm77.goods.domain.acl.InventoryStockProvider;
import com.github.chenzm77.goods.domain.acl.MarketingCouponProvider;
import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.activity.service.ActivityDomainService;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.vo.AvailableCouponInfo;
import com.github.chenzm77.goods.domain.product.model.vo.GroupBuyShopDetail;
import com.github.chenzm77.goods.domain.product.model.vo.ProductIndexSnapshot;
import com.github.chenzm77.goods.domain.product.model.vo.SaleableInventoryVO;
import com.github.chenzm77.goods.domain.product.service.ProductDomainService;
import com.github.chenzm77.goods.domain.sales.model.aggregate.ProductSalesStats;
import com.github.chenzm77.goods.domain.sales.repository.ProductSalesRepository;
import com.github.chenzm77.goods.domain.service.impl.GoodsDomainServiceImpl;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GoodsDomainServiceImplTest {
    private final ProductDomainService products = mock(ProductDomainService.class);
    private final ActivityDomainService activities = mock(ActivityDomainService.class);
    private final GroupBuyActivityStatsProvider groupbuy = mock(GroupBuyActivityStatsProvider.class);
    private final InventoryStockProvider inventory = mock(InventoryStockProvider.class);
    private final MarketingCouponProvider marketing = mock(MarketingCouponProvider.class);
    private final ProductSalesRepository sales = mock(ProductSalesRepository.class);
    private GoodsDomainServiceImpl service;

    @BeforeEach
    void setUp() {
        reset(products, activities, groupbuy, inventory, marketing, sales);
        service = new GoodsDomainServiceImpl();
        ReflectionTestUtils.setField(service, "productDomainService", products);
        ReflectionTestUtils.setField(service, "activityDomainService", activities);
        ReflectionTestUtils.setField(service, "groupBuyActivityStatsProvider", groupbuy);
        ReflectionTestUtils.setField(service, "inventoryStockProvider", inventory);
        ReflectionTestUtils.setField(service, "marketingCouponProvider", marketing);
        ReflectionTestUtils.setField(service, "productSalesRepository", sales);
        when(products.requireSpu(100L)).thenReturn(Spu.builder().id(100L)
                .skus(Collections.emptyList()).build());
    }

    @Test
    void detailUsesSalesProjectionAndUserCoupons() {
        when(sales.findBySpuId(100L)).thenReturn(ProductSalesStats.builder()
                .spuId(100L).effectiveSaleQuantity(8L).refundedQuantity(3L).version(2L).build());
        when(marketing.queryAvailableCouponsAsync(7L, 100L)).thenReturn(CompletableFuture.completedFuture(
                Collections.singletonList(AvailableCouponInfo.builder()
                        .userCouponId(9L).spuId(100L).discountAmount(200L).build())));

        GoodsDomainService.ProductDetailResult result = service.queryProductDetailAsync(7L, 100L).join();

        assertEquals(5L, result.getSales());
        assertEquals(1, result.getAvailableCoupons().size());
        assertTrue(result.isCouponInfoAvailable());
    }

    @Test
    void marketingFailureOnlyDegradesCouponBlock() {
        when(marketing.queryAvailableCouponsAsync(7L, 100L))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("unavailable")));

        GoodsDomainService.ProductDetailResult result = service.queryProductDetailAsync(7L, 100L).join();

        assertFalse(result.isCouponInfoAvailable());
        assertTrue(result.getAvailableCoupons().isEmpty());
    }

    @Test
    void indexSnapshotNeverFallsBackToLegacySpuSales() {
        ProductIndexSnapshot result = service.queryProductIndexSnapshot(100L);

        assertEquals(0L, result.getSales().getNet());
        assertEquals(0L, result.getSales().getVersion());
    }

    @Test
    void startsAllThreeCallsBeforeAnyCompletesAndRestoresContextWhenAssembling() throws Exception {
        when(products.requireSpu(100L)).thenReturn(Spu.builder().id(100L)
                .skus(List.of(Sku.builder().id(101L).build())).build());
        when(activities.getCurrentActivity(100L)).thenReturn(Activity.builder().id(200L).build());
        CompletableFuture<GroupBuyShopDetail> group = new CompletableFuture<>();
        CompletableFuture<List<SaleableInventoryVO>> stock = new CompletableFuture<>();
        CompletableFuture<List<AvailableCouponInfo>> coupons = new CompletableFuture<>();
        when(groupbuy.queryShopDetailAsync(200L)).thenReturn(group);
        when(inventory.batchQuerySaleableInventoryAsync(List.of(101L), 200L)).thenReturn(stock);
        when(marketing.queryAvailableCouponsAsync(7L, 100L)).thenReturn(coupons);

        ContextKey<String> requestKey = ContextKey.named("goods-test-request");
        CompletableFuture<GoodsDomainService.ProductDetailResult> detail;
        try (Scope scope = Context.current().with(requestKey, "request-A").makeCurrent()) {
            detail = service.queryProductDetailAsync(7L, 100L);
        }
        verify(groupbuy).queryShopDetailAsync(200L);
        verify(inventory).batchQuerySaleableInventoryAsync(List.of(101L), 200L);
        verify(marketing).queryAvailableCouponsAsync(7L, 100L);
        verify(sales).findBySpuId(100L);
        assertFalse(detail.isDone());

        SaleableInventoryVO item = mock(SaleableInventoryVO.class);
        when(item.getSkuId()).thenAnswer(invocation -> {
            assertEquals("request-A", Context.current().get(requestKey));
            return 101L;
        });
        stock.complete(List.of(item));
        coupons.complete(List.of());
        assertFalse(detail.isDone());

        // 最后一个 RPC 在另一个请求的线程上完成，组装必须恢复 A，完成后还原 B。
        try (var executor = Executors.newSingleThreadExecutor()) {
            executor.submit(() -> {
                try (Scope scope = Context.current().with(requestKey, "request-B").makeCurrent()) {
                    group.complete(GroupBuyShopDetail.builder().activityId(200L).build());
                    assertEquals("request-B", Context.current().get(requestKey));
                }
                assertNull(Context.current().get(requestKey));
            }).get(3, TimeUnit.SECONDS);
        }
        var result = detail.get(3, TimeUnit.SECONDS);
        assertSame(item, result.getStockMap().get(101L));
        assertEquals(200L, result.getGroupBuyDetail().getActivityId());
        assertTrue(result.isInventoryAvailable());
        assertTrue(result.isCouponInfoAvailable());
    }

    @Test
    void inventoryAndCouponFailuresOnlyDegradeTheirOwnBlocks() {
        when(products.requireSpu(100L)).thenReturn(Spu.builder().id(100L)
                .skus(List.of(Sku.builder().id(101L).build())).build());
        when(inventory.batchQuerySaleableInventoryAsync(List.of(101L), null))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("inventory unavailable")));
        when(marketing.queryAvailableCouponsAsync(7L, 100L))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("marketing unavailable")));
        when(sales.findBySpuId(100L)).thenReturn(ProductSalesStats.builder()
                .effectiveSaleQuantity(8L).refundedQuantity(3L).build());

        var result = service.queryProductDetailAsync(7L, 100L).join();

        assertEquals(100L, result.getSpu().getId());
        assertEquals(5L, result.getSales());
        assertFalse(result.isInventoryAvailable());
        assertTrue(result.getStockMap().isEmpty());
        assertFalse(result.isCouponInfoAvailable());
        assertTrue(result.getAvailableCoupons().isEmpty());
    }

    @Test
    void anonymousDetailWithoutActivityOrSkusDoesNotMakeRemoteCalls() {
        var result = service.queryProductDetailAsync(null, 100L).join();

        verifyNoInteractions(groupbuy, inventory, marketing);
        assertTrue(result.isCouponInfoAvailable());
        assertTrue(result.isInventoryAvailable());
        assertNull(result.getGroupBuyDetail());
    }

    @Test
    void invalidProductFailsBeforeAnyRemoteRequest() {
        IllegalStateException failure = new IllegalStateException("product unavailable");
        when(products.requireSpu(100L)).thenThrow(failure);

        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> service.queryProductDetailAsync(7L, 100L)));
        verifyNoInteractions(groupbuy, inventory, marketing, sales);
    }
}
