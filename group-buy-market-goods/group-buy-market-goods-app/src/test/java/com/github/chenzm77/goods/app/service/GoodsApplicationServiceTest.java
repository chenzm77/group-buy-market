package com.github.chenzm77.goods.app.service;

import com.github.chenzm77.goods.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.model.entity.SpecKey;
import com.github.chenzm77.goods.domain.product.model.entity.SpecValue;
import com.github.chenzm77.goods.domain.product.service.ProductDomainService;
import com.github.chenzm77.goods.domain.service.GoodsDomainService;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GoodsApplicationServiceTest {
    private final ProductDomainService productDomainService = mock(ProductDomainService.class);
    private final IntegrationMessagePublisher publisher = mock(IntegrationMessagePublisher.class);
    private GoodsApplicationService service;

    @BeforeEach
    void setUp() {
        reset(productDomainService, publisher);
        service = new GoodsApplicationService();
        ReflectionTestUtils.setField(service, "productDomainService", productDomainService);
        ReflectionTestUtils.setField(service, "integrationMessagePublisher", publisher);
    }

    @Test
    void createSpuUsesGeneratedIdAndDefinitionsWithoutPersistentIds() {
        when(productDomainService.createSpu(any(Spu.class))).thenReturn(100L);
        Spu command = Spu.builder()
                .name("纯棉短袖")
                .specKeys(Collections.singletonList(SpecKey.builder()
                        .specName("颜色")
                        .values(Collections.singletonList(
                                SpecValue.builder().specValue("红色").build()))
                        .build()))
                .build();

        Long spuId = service.createSpu(command);

        assertEquals(100L, spuId);
        org.mockito.ArgumentCaptor<Spu> spuCaptor = org.mockito.ArgumentCaptor.forClass(Spu.class);
        verify(productDomainService).createSpu(spuCaptor.capture());
        assertNull(spuCaptor.getValue().getId());
        assertNull(spuCaptor.getValue().getSpecKeys().get(0).getId());
        assertNull(spuCaptor.getValue().getSpecKeys().get(0).getValues().get(0).getId());
        verify(publisher).publish(eq("goods.event.topic"), eq("ProductChanged"), any(),
                eq("100"), eq(null), eq("100"));
    }

    @Test
    void createSkuPassesSelectedValueIdsAndPublishesWithGeneratedSpuContext() {
        when(productDomainService.createSku(any(Sku.class), eq(Arrays.asList(11L, 21L))))
                .thenReturn(500L);
        Sku command = Sku.builder()
                .spuId(100L)
                .price(9900L)
                .build();

        Long skuId = service.createSku(command, Arrays.asList(11L, 21L));

        assertEquals(500L, skuId);
        verify(productDomainService).createSku(any(Sku.class), eq(Arrays.asList(11L, 21L)));
        verify(publisher).publish(eq("goods.event.topic"), eq("ProductChanged"), any(),
                eq("100"), eq(null), eq("100"));
    }

    @Test
    void asyncDetailReturnsInternalResultWithoutBlocking() throws Exception {
        GoodsDomainService domain = mock(GoodsDomainService.class);
        ReflectionTestUtils.setField(service, "goodsDomainService", domain);
        CompletableFuture<GoodsDomainService.ProductDetailResult> pending = new CompletableFuture<>();
        when(domain.queryProductDetailAsync(7L, 100L)).thenReturn(pending);
        ContextKey<String> key = ContextKey.named("goods-app-test-request");
        Spu spu = mock(Spu.class);
        when(spu.getId()).thenAnswer(invocation -> {
            return 100L;
        });
        var result = new GoodsDomainService.ProductDetailResult(
                spu, null, null, Map.of(), true, 5L, List.of(), true);

        CompletableFuture<GoodsDomainService.ProductDetailResult> detail;
        try (Scope scope = Context.current().with(key, "request-A").makeCurrent()) {
            detail = service.queryProductDetailAsync(7L, 100L);
        }
        org.junit.jupiter.api.Assertions.assertFalse(detail.isDone());
        try (var executor = Executors.newSingleThreadExecutor()) {
            executor.submit(() -> {
                pending.complete(result);
                assertNull(Context.current().get(key));
            }).get(3, TimeUnit.SECONDS);
        }
        assertEquals(100L, detail.get(3, TimeUnit.SECONDS).getSpu().getId());
        assertEquals(5L, detail.join().getSales());
    }
}
