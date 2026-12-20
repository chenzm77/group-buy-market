package com.github.chenzm77.goods.app.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.goods.api.dto.OrderProductRequestDTO;
import com.github.chenzm77.goods.api.dto.ProductDetailDTO;
import com.github.chenzm77.goods.api.dto.ProductDetailRequestDTO;
import com.github.chenzm77.goods.api.dto.ProductIndexSnapshotDTO;
import com.github.chenzm77.goods.api.dto.ProductIndexSnapshotRequestDTO;
import com.github.chenzm77.goods.app.acl.AvailableCouponInfo;
import com.github.chenzm77.goods.app.acl.GroupBuyActivityStatsProvider;
import com.github.chenzm77.goods.app.acl.GroupBuyShopDetail;
import com.github.chenzm77.goods.app.acl.InventoryStockProvider;
import com.github.chenzm77.goods.app.acl.MarketingCouponProvider;
import com.github.chenzm77.goods.app.acl.SaleableInventoryVO;
import com.github.chenzm77.goods.app.port.ProductDetailCache;
import com.github.chenzm77.goods.app.port.ProductPublication;
import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.activity.model.vo.ScheduledActivityPrice;
import com.github.chenzm77.goods.domain.activity.model.entity.ActivityItem;
import com.github.chenzm77.goods.domain.activity.service.ActivityDomainService;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.valueobject.SkuSpec;
import com.github.chenzm77.goods.domain.product.service.ProductDomainService;
import com.github.chenzm77.goods.domain.sales.model.aggregate.ProductSalesStats;
import com.github.chenzm77.goods.domain.sales.service.SalesDomainService;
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

class GoodsApplicationQueriesTest {
    private final ProductPublication publication = mock(ProductPublication.class);
    private final ProductDomainService products = mock(ProductDomainService.class);
    private final ProductDetailCache detailCache = mock(ProductDetailCache.class);
    private final ActivityDomainService activities = mock(ActivityDomainService.class);
    private final GroupBuyActivityStatsProvider groupbuy = mock(GroupBuyActivityStatsProvider.class);
    private final InventoryStockProvider inventory = mock(InventoryStockProvider.class);
    private final MarketingCouponProvider marketing = mock(MarketingCouponProvider.class);
    private final SalesDomainService sales = mock(SalesDomainService.class);
    private static final ProductDetailRequestDTO DETAIL_REQUEST =
            ProductDetailRequestDTO.builder().spuId(100L).build();
    private static final ProductIndexSnapshotRequestDTO INDEX_REQUEST =
            ProductIndexSnapshotRequestDTO.builder().spuId(100L).build();
    private GoodsApplicationService service;

    @BeforeEach
    void setUp() {
        reset(products, activities, groupbuy, inventory, marketing, sales);
        service = new GoodsApplicationService();
        when(publication.readIndexState(100L)).thenReturn(new ProductPublication.IndexState(7L, 1));
        ReflectionTestUtils.setField(service, "publication", publication);
        ReflectionTestUtils.setField(service, "productDomainService", products);
        ReflectionTestUtils.setField(service, "productDetailCache", detailCache);
        ReflectionTestUtils.setField(service, "activityDomainService", activities);
        ReflectionTestUtils.setField(service, "groupBuyActivityStatsProvider", groupbuy);
        ReflectionTestUtils.setField(service, "inventoryStockProvider", inventory);
        ReflectionTestUtils.setField(service, "marketingCouponProvider", marketing);
        ReflectionTestUtils.setField(service, "salesDomainService", sales);
        Spu product = Spu.builder().id(100L).status(1).skus(Collections.emptyList()).build();
        when(products.requireSpu(100L)).thenReturn(product);
        when(detailCache.requireSpu(100L)).thenReturn(product);
    }

    @Test
    void orderProductChecksMultipleSkusLocallyAndReturnsTheirActivityPrices() {
        when(products.requireSpu(100L)).thenReturn(Spu.builder().id(100L).status(1)
                .name("短袖").mainImage("spu.jpg")
                .skus(List.of(Sku.builder().id(101L).status(1).price(800L).image("blue.jpg")
                                .specs(List.of(SkuSpec.builder().specName("颜色").specValue("蓝").build())).build(),
                        Sku.builder().id(102L).status(1).price(900L).build())).build());
        when(activities.getCurrentActivity(100L)).thenReturn(Activity.builder().id(200L).groupSize(3)
                .items(List.of(ActivityItem.builder().skuId(101L).seckillPrice(500L).build(),
                        ActivityItem.builder().skuId(102L).seckillPrice(600L).build())).build());

        var result = service.queryOrderProduct(OrderProductRequestDTO.builder().spuId(100L)
                .skuIds(List.of(101L, 102L)).activityId(200L).build());

        assertEquals(3, result.getGroupSize());
        assertEquals(2, result.getSkuPrices().size());
        assertEquals(101L, result.getSkuPrices().getFirst().getSkuId());
        assertEquals(800L, result.getSkuPrices().getFirst().getSkuPrice());
        assertEquals("短袖", result.getSkuPrices().getFirst().getSpuName());
        assertEquals("blue.jpg", result.getSkuPrices().getFirst().getImage());
        assertEquals("颜色：蓝", result.getSkuPrices().getFirst().getSpecDescription());
        assertEquals("spu.jpg", result.getSkuPrices().getLast().getImage());
        assertEquals(600L, result.getSkuPrices().getLast().getActivityPrice());
        verifyNoInteractions(detailCache, groupbuy, inventory, marketing, sales);
    }

    @Test
    void orderProductRejectsAnExpiredActivityIdAndOrdinaryOrdersDuringAnActivity() {
        when(products.requireSpu(100L)).thenReturn(Spu.builder().id(100L).status(1).build());
        when(activities.getCurrentActivity(100L)).thenReturn(Activity.builder().id(200L).build());

        var request = OrderProductRequestDTO.builder().spuId(100L).skuIds(List.of(101L))
                .activityId(199L).build();
        assertEquals("拼团活动已变更或结束",
                assertThrows(AppException.class, () -> service.queryOrderProduct(request)).getMessage());
        request.setActivityId(null);
        assertEquals("商品正在拼团，须按活动下单",
                assertThrows(AppException.class, () -> service.queryOrderProduct(request)).getMessage());
    }

    @Test
    void orderProductRejectsADisabledSku() {
        when(products.requireSpu(100L)).thenReturn(Spu.builder().id(100L).status(1)
                .skus(List.of(Sku.builder().id(101L).status(0).price(800L).build())).build());
        var request = OrderProductRequestDTO.builder().spuId(100L).skuIds(List.of(101L)).build();

        assertEquals("SKU 不可售 skuId=101",
                assertThrows(AppException.class, () -> service.queryOrderProduct(request)).getMessage());
    }

    @Test
    void detailUsesCumulativeSalesAndUserCoupons() {
        when(sales.findStatsBySpuId(100L)).thenReturn(ProductSalesStats.builder()
                .spuId(100L).effectiveSaleQuantity(8L).version(2L).build());
        when(marketing.queryAvailableCouponsAsync(7L, 100L)).thenReturn(CompletableFuture.completedFuture(
                Collections.singletonList(AvailableCouponInfo.builder()
                        .userCouponId(9L).spuId(100L).discountAmount(200L).build())));

        ProductDetailDTO result = service.queryProductDetailAsync(7L, DETAIL_REQUEST).join();

        assertEquals(8L, result.getSales());
        assertEquals(1, result.getAvailableCoupons().size());
        assertTrue(result.getCouponInfoAvailable());
    }

    @Test
    void marketingFailureOnlyDegradesCouponBlock() {
        when(marketing.queryAvailableCouponsAsync(7L, 100L))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("unavailable")));

        ProductDetailDTO result = service.queryProductDetailAsync(7L, DETAIL_REQUEST).join();

        assertFalse(result.getCouponInfoAvailable());
        assertTrue(result.getAvailableCoupons().isEmpty());
    }

    @Test
    void deletedProductStillReturnsTheRevisionWithoutLoadingTheAggregate() {
        when(publication.readIndexState(100L)).thenReturn(new ProductPublication.IndexState(8L, null));
        ProductIndexSnapshotDTO result = service.queryProductIndexSnapshot(INDEX_REQUEST);
        assertEquals(8L, result.getProductVersion());
        assertEquals(2, result.getStatus());
        assertTrue(result.getActivities().isEmpty());
        org.mockito.Mockito.verifyNoInteractions(products, activities);
    }

    @Test
    void indexSnapshotNeverFallsBackToLegacySpuSales() {
        ProductIndexSnapshotDTO result = service.queryProductIndexSnapshot(INDEX_REQUEST);

        assertEquals(0L, result.getSales().getEffective());
        assertEquals(0L, result.getSales().getVersion());
    }

    @Test
    void indexSnapshotUsesLocalSkuPricesActivityAndSales() {
        when(products.requireSpu(100L)).thenReturn(Spu.builder().id(100L)
                .skus(List.of(Sku.builder().id(101L).price(4900L).status(1).build())).build());
        when(activities.getScheduledPrices(100L)).thenReturn(List.of(
                new ScheduledActivityPrice(200L, 10L, 20L, 2900L),
                new ScheduledActivityPrice(201L, 30L, 40L, 3900L)));
        when(sales.findStatsBySpuId(100L)).thenReturn(ProductSalesStats.builder()
                .effectiveSaleQuantity(8L).version(2L).build());

        ProductIndexSnapshotDTO result = service.queryProductIndexSnapshot(INDEX_REQUEST);

        assertEquals(7L, result.getProductVersion());
        assertEquals(4900L, result.getSkuPrices().getFirst().getPrice());
        assertEquals(2, result.getActivities().size());
        assertEquals(200L, result.getActivities().getFirst().getActivityId());
        assertEquals(2900L, result.getActivities().getFirst().getMinPrice());
        assertEquals(30L, result.getActivities().getLast().getStartTime());
        assertEquals(8L, result.getSales().getEffective());
        assertEquals(2L, result.getSales().getVersion());
        verifyNoInteractions(detailCache, groupbuy, inventory, marketing);
    }

    @Test
    void startsAllThreeCallsBeforeAnyCompletesAndRestoresContextWhenAssembling() throws Exception {
        when(detailCache.requireSpu(100L)).thenReturn(Spu.builder().id(100L).status(1)
                .skus(List.of(Sku.builder().id(101L).build())).build());
        when(activities.getCurrentActivity(100L)).thenReturn(Activity.builder().id(200L).build());
        CompletableFuture<GroupBuyShopDetail> group = new CompletableFuture<>();
        CompletableFuture<List<SaleableInventoryVO>> stock = new CompletableFuture<>();
        CompletableFuture<List<AvailableCouponInfo>> coupons = new CompletableFuture<>();
        when(groupbuy.queryShopDetailAsync(200L)).thenReturn(group);
        when(inventory.batchQuerySaleableInventoryAsync(List.of(101L), 200L)).thenReturn(stock);
        when(marketing.queryAvailableCouponsAsync(7L, 100L)).thenReturn(coupons);

        ContextKey<String> requestKey = ContextKey.named("goods-test-request");
        CompletableFuture<ProductDetailDTO> detail;
        try (Scope scope = Context.current().with(requestKey, "request-A").makeCurrent()) {
            detail = service.queryProductDetailAsync(7L, DETAIL_REQUEST);
        }
        verify(groupbuy).queryShopDetailAsync(200L);
        verify(inventory).batchQuerySaleableInventoryAsync(List.of(101L), 200L);
        verify(marketing).queryAvailableCouponsAsync(7L, 100L);
        verify(sales).findStatsBySpuId(100L);
        assertFalse(detail.isDone());

        SaleableInventoryVO item = mock(SaleableInventoryVO.class);
        when(item.getSkuId()).thenAnswer(invocation -> {
            assertEquals("request-A", Context.current().get(requestKey));
            return 101L;
        });
        when(item.getAvailableStock()).thenAnswer(invocation -> {
            assertEquals("request-A", Context.current().get(requestKey));
            return 4;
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
        assertEquals(4, result.getSkus().getFirst().getAvailableStock());
        assertEquals(200L, result.getActivityStats().getActivityId());
        assertTrue(result.getInventoryAvailable());
        assertTrue(result.getCouponInfoAvailable());
    }

    @Test
    void inventoryAndCouponFailuresOnlyDegradeTheirOwnBlocks() {
        when(detailCache.requireSpu(100L)).thenReturn(Spu.builder().id(100L).status(1)
                .skus(List.of(Sku.builder().id(101L).build())).build());
        when(inventory.batchQuerySaleableInventoryAsync(List.of(101L), null))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("inventory unavailable")));
        when(marketing.queryAvailableCouponsAsync(7L, 100L))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("marketing unavailable")));
        when(sales.findStatsBySpuId(100L)).thenReturn(ProductSalesStats.builder()
                .effectiveSaleQuantity(8L).build());

        var result = service.queryProductDetailAsync(7L, DETAIL_REQUEST).join();

        assertEquals(100L, result.getSpuId());
        assertEquals(8L, result.getSales());
        assertFalse(result.getInventoryAvailable());
        assertEquals("UNKNOWN", result.getSkus().getFirst().getStockStatus());
        assertNull(result.getSkus().getFirst().getAvailableStock());
        assertFalse(result.getCouponInfoAvailable());
        assertTrue(result.getAvailableCoupons().isEmpty());
    }

    @Test
    void anonymousDetailWithoutActivityOrSkusDoesNotMakeRemoteCalls() {
        var result = service.queryProductDetailAsync(null, DETAIL_REQUEST).join();

        verifyNoInteractions(groupbuy, inventory, marketing);
        assertTrue(result.getCouponInfoAvailable());
        assertTrue(result.getInventoryAvailable());
        assertNull(result.getActivityStats());
    }

    @Test
    void invalidProductFailsBeforeAnyRemoteRequest() {
        IllegalStateException failure = new IllegalStateException("product unavailable");
        when(detailCache.requireSpu(100L)).thenThrow(failure);

        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> service.queryProductDetailAsync(7L, DETAIL_REQUEST)));
        verifyNoInteractions(groupbuy, inventory, marketing, sales);
    }

    @Test
    void publicDetailRejectsDraftBeforeAnyRemoteCall() {
        when(detailCache.requireSpu(100L)).thenReturn(Spu.builder().id(100L).status(0).build());
        assertThrows(AppException.class, () -> service.queryProductDetailAsync(7L, DETAIL_REQUEST));
        verifyNoInteractions(groupbuy, inventory, marketing, sales);
    }

    @Test
    void adminPreviewIncludesDraftAndSkipsRemoteCalls() {
        when(products.requireSpu(100L)).thenReturn(Spu.builder().id(100L).status(0).build());
        assertEquals(0, service.previewProduct(DETAIL_REQUEST).getStatus());
        verifyNoInteractions(detailCache, groupbuy, inventory, marketing);
    }
}
