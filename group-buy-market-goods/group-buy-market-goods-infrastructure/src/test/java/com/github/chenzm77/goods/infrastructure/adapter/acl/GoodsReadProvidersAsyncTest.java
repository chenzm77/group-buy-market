package com.github.chenzm77.goods.infrastructure.adapter.acl;

import com.github.chenzm77.groupbuy.api.v1_0_0.IGroupBuyService;
import com.github.chenzm77.groupbuy.api.v1_0_0.dto.ShopDetailGroupResponseDTO;
import com.github.chenzm77.inventory.api.v1_0_0.IInventoryService;
import com.github.chenzm77.inventory.api.v1_0_0.dto.SaleableInventoryDTO;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import org.apache.dubbo.rpc.RpcContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GoodsReadProvidersAsyncTest {
    @AfterEach
    void clearRpcContext() {
        RpcContext.removeContext();
    }

    @Test
    void inventoryUsesNativePendingFutureAndMapsUnderRequestContext() throws Exception {
        IInventoryService rpc = mock(IInventoryService.class);
        InventoryStockProviderImpl provider = new InventoryStockProviderImpl();
        ReflectionTestUtils.setField(provider, "inventoryService", rpc);
        CompletableFuture<List<SaleableInventoryDTO>> response = new CompletableFuture<>();
        when(rpc.batchQuerySaleableInventory(List.of(101L), 200L)).thenAnswer(invocation -> {
            assertEquals("true", RpcContext.getServiceContext().getAttachment("async"));
            RpcContext.getServiceContext().setFuture(response);
            return null;
        });
        ContextKey<String> key = ContextKey.named("inventory-callback-test");
        SaleableInventoryDTO dto = mock(SaleableInventoryDTO.class);
        when(dto.getSkuId()).thenAnswer(invocation -> {
            assertEquals("request-A", Context.current().get(key));
            return 101L;
        });

        CompletableFuture<?> detail;
        try (Scope scope = Context.current().with(key, "request-A").makeCurrent()) {
            detail = provider.batchQuerySaleableInventoryAsync(List.of(101L), 200L);
        }
        assertFalse(detail.isDone());
        assertNull(RpcContext.getServiceContext().getAttachment("async"));

        try (var executor = Executors.newSingleThreadExecutor()) {
            executor.submit(() -> {
                response.complete(List.of(dto));
                assertNull(Context.current().get(key));
            }).get(3, TimeUnit.SECONDS);
        }
        assertEquals(1, ((List<?>) detail.get(3, TimeUnit.SECONDS)).size());
    }

    @Test
    void inventoryFailureRemainsExceptionalSoDomainCanMarkItUnavailable() {
        IInventoryService rpc = mock(IInventoryService.class);
        InventoryStockProviderImpl provider = new InventoryStockProviderImpl();
        ReflectionTestUtils.setField(provider, "inventoryService", rpc);
        RuntimeException failure = new RuntimeException("unavailable");
        when(rpc.batchQuerySaleableInventory(List.of(101L), null)).thenAnswer(invocation -> {
            RpcContext.getServiceContext().setFuture(CompletableFuture.failedFuture(failure));
            return null;
        });

        assertSame(failure, assertThrows(CompletionException.class,
                () -> provider.batchQuerySaleableInventoryAsync(List.of(101L), null).join()).getCause());
    }

    @Test
    void groupbuyFailureStillReturnsNullAndNullActivityDoesNotCallRpc() {
        IGroupBuyService rpc = mock(IGroupBuyService.class);
        GroupBuyActivityStatsProviderImpl provider = new GroupBuyActivityStatsProviderImpl();
        ReflectionTestUtils.setField(provider, "groupBuyService", rpc);
        assertNull(provider.queryShopDetailAsync(null).join());
        verifyNoInteractions(rpc);
        CompletableFuture<ShopDetailGroupResponseDTO> response = new CompletableFuture<>();
        when(rpc.serveForShopDetail(any())).thenAnswer(invocation -> {
            RpcContext.getServiceContext().setFuture(response);
            return null;
        });

        var detail = provider.queryShopDetailAsync(200L);
        assertFalse(detail.isDone());
        response.completeExceptionally(new RuntimeException("unavailable"));
        assertNull(detail.join());
    }
}
