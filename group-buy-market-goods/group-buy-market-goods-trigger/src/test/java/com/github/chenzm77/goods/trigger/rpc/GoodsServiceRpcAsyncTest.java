package com.github.chenzm77.goods.trigger.rpc;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.goods.api.v1_0_0.dto.ProductDetailDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.ProductDetailRequestDTO;
import com.github.chenzm77.goods.app.service.GoodsApplicationService;
import com.github.chenzm77.goods.trigger.context.RpcUserContext;
import com.github.chenzm77.goods.types.enums.ResponseCode;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.dubbo.rpc.AsyncContextImpl;
import org.apache.dubbo.rpc.RpcContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GoodsServiceRpcAsyncTest {
    private final GoodsApplicationService application = mock(GoodsApplicationService.class);
    private GoodsServiceRpc service;

    @BeforeEach
    void setUp() {
        RpcContext.removeContext();
        service = new GoodsServiceRpc();
        ReflectionTestUtils.setField(service, "goodsApplicationService", application);
        ReflectionTestUtils.setField(service, "rpcUserContext", new RpcUserContext());
        RpcContext.getServerAttachment().setAttachment(RpcUserContext.USER_ID, "7");
    }

    @AfterEach
    void tearDown() {
        RpcContext.removeContext();
    }

    @Test
    void returnsImmediatelyAndWritesResultWithOriginalContextOnCompletion() throws Exception {
        CompletableFuture<ProductDetailDTO> pending = new CompletableFuture<>();
        when(application.queryProductDetailAsync(7L, request())).thenReturn(pending);
        ContextKey<String> key = ContextKey.named("goods-rpc-test-request");
        try (Scope scope = Context.current().with(key, "request-A").makeCurrent()) {
            assertNull(service.queryProductDetail(request()));
        }
        CompletableFuture<Object> response = responseFuture();
        assertFalse(response.isDone());
        AtomicReference<String> responseContext = new AtomicReference<>();
        response.whenComplete((value, error) -> responseContext.set(Context.current().get(key)));
        ProductDetailDTO detail = ProductDetailDTO.builder().spuId(100L).build();

        try (var executor = Executors.newSingleThreadExecutor()) {
            executor.submit(() -> {
                try (Scope scope = Context.current().with(key, "request-B").makeCurrent()) {
                    pending.complete(detail);
                    assertEquals("request-B", Context.current().get(key));
                }
                assertNull(Context.current().get(key));
            }).get(3, TimeUnit.SECONDS);
        }

        assertSame(detail, response.get(3, TimeUnit.SECONDS));
        assertEquals("request-A", responseContext.get());
        verify(application).queryProductDetailAsync(7L, request());
    }

    @Test
    void alreadyCompletedFutureStillWritesTheRealDto() {
        ProductDetailDTO detail = ProductDetailDTO.builder().spuId(100L).build();
        when(application.queryProductDetailAsync(7L, request()))
                .thenReturn(CompletableFuture.completedFuture(detail));

        assertNull(service.queryProductDetail(request()));
        assertTrue(RpcContext.getServerAttachment().isAsyncStarted());
        assertSame(detail, responseFuture().join());
    }

    @Test
    void completionWrappersDoNotHideAppExceptionFromTheProviderFilter() {
        AppException failure = new AppException(ResponseCode.INVALID_PARAMETER.getCode(),
                ResponseCode.INVALID_PARAMETER.getInfo(), ResponseCode.INVALID_PARAMETER.getCategory());
        when(application.queryProductDetailAsync(7L, request())).thenReturn(
                CompletableFuture.failedFuture(new CompletionException(new CompletionException(failure))));

        service.queryProductDetail(request());

        assertSame(failure, assertThrows(CompletionException.class, () -> responseFuture().join()).getCause());
    }

    @Test
    void synchronousValidationFailureStillUsesTheNormalExceptionPath() {
        IllegalArgumentException failure = new IllegalArgumentException("invalid product");
        when(application.queryProductDetailAsync(7L, request())).thenThrow(failure);

        assertSame(failure, assertThrows(IllegalArgumentException.class,
                () -> service.queryProductDetail(request())));
        assertFalse(RpcContext.getServerAttachment().isAsyncStarted());
    }

    private ProductDetailRequestDTO request() {
        return ProductDetailRequestDTO.builder().spuId(100L).build();
    }

    private CompletableFuture<Object> responseFuture() {
        return ((AsyncContextImpl) RpcContext.getServerAttachment().getAsyncContext()).getInternalFuture();
    }
}
