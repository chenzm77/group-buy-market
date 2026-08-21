package com.github.chenzm77.goods.domain.service;

import com.github.chenzm77.goods.domain.acl.GroupBuyActivityStatsProvider;
import com.github.chenzm77.goods.domain.acl.InventoryStockProvider;
import com.github.chenzm77.goods.domain.acl.MarketingCouponProvider;
import com.github.chenzm77.goods.domain.activity.service.ActivityDomainService;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.vo.AvailableCouponInfo;
import com.github.chenzm77.goods.domain.product.model.vo.ProductIndexSnapshot;
import com.github.chenzm77.goods.domain.product.service.ProductDomainService;
import com.github.chenzm77.goods.domain.sales.model.aggregate.ProductSalesStats;
import com.github.chenzm77.goods.domain.sales.repository.ProductSalesRepository;
import com.github.chenzm77.goods.domain.service.impl.GoodsDomainServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;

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
        when(products.requireSpu(100L)).thenReturn(Spu.builder().id(100L).sales(999L)
                .skus(Collections.emptyList()).build());
    }

    @Test
    void detailUsesSalesProjectionAndUserCoupons() {
        when(sales.findBySpuId(100L)).thenReturn(ProductSalesStats.builder()
                .spuId(100L).effectiveSaleQuantity(8L).refundedQuantity(3L).version(2L).build());
        when(marketing.queryAvailableCoupons(7L, 100L)).thenReturn(Collections.singletonList(
                AvailableCouponInfo.builder().userCouponId(9L).spuId(100L).discountAmount(200L).build()));

        GoodsDomainService.ProductDetailResult result = service.queryProductDetail(7L, 100L);

        assertEquals(5L, result.getSales());
        assertEquals(1, result.getAvailableCoupons().size());
        assertTrue(result.isCouponInfoAvailable());
    }

    @Test
    void marketingFailureOnlyDegradesCouponBlock() {
        when(marketing.queryAvailableCoupons(7L, 100L)).thenThrow(new RuntimeException("unavailable"));

        GoodsDomainService.ProductDetailResult result = service.queryProductDetail(7L, 100L);

        assertFalse(result.isCouponInfoAvailable());
        assertTrue(result.getAvailableCoupons().isEmpty());
    }

    @Test
    void indexSnapshotNeverFallsBackToLegacySpuSales() {
        ProductIndexSnapshot result = service.queryProductIndexSnapshot(100L);

        assertEquals(0L, result.getSales().getNet());
        assertEquals(0L, result.getSales().getVersion());
    }
}
