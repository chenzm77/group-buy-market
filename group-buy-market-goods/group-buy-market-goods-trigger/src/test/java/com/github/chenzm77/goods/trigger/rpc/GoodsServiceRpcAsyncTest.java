package com.github.chenzm77.goods.trigger.rpc;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.goods.api.dto.ProductDetailDTO;
import com.github.chenzm77.goods.api.dto.ProductDetailRequestDTO;
import com.github.chenzm77.goods.app.service.GoodsApplicationService;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.service.GoodsDomainService;
import com.github.chenzm77.goods.trigger.context.RpcUserContext;
import com.github.chenzm77.goods.types.enums.ResponseCode;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import org.apache.dubbo.rpc.AsyncContextImpl;
import org.apache.dubbo.rpc.RpcContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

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
        CompletableFuture<GoodsDomainService.ProductDetailResult> pending = new CompletableFuture<>();
        when(application.queryProductDetailAsync(7L, 100L)).thenReturn(pending);
        ContextKey<String> key = ContextKey.named("goods-rpc-test-request");
        try (Scope scope = Context.current().with(key, "request-A").makeCurrent()) {
            assertNull(service.queryProductDetail(request()));
        }
        CompletableFuture<Object> response = responseFuture();
        assertFalse(response.isDone());
        AtomicReference<String> responseContext = new AtomicReference<>();
        response.whenComplete((value, error) -> responseContext.set(Context.current().get(key)));
        Spu spu = mock(Spu.class);
        when(spu.getId()).thenAnswer(invocation -> {
            // DTO 映射也必须在原始请求上下文中执行，不能继承完成回调线程的 request-B。
            assertEquals("request-A", Context.current().get(key));
            return 100L;
        });
        GoodsDomainService.ProductDetailResult detail = new GoodsDomainService.ProductDetailResult(
                spu, null, null, java.util.Map.of(), true, 0L, java.util.List.of(), true);

        try (var executor = Executors.newSingleThreadExecutor()) {
            executor.submit(() -> {
                try (Scope scope = Context.current().with(key, "request-B").makeCurrent()) {
                    pending.complete(detail);
                    assertEquals("request-B", Context.current().get(key));
                }
                assertNull(Context.current().get(key));
            }).get(3, TimeUnit.SECONDS);
        }

        assertEquals(100L, ((ProductDetailDTO) response.get(3, TimeUnit.SECONDS)).getSpuId());
        assertEquals("request-A", responseContext.get());
        verify(application).queryProductDetailAsync(7L, 100L);
    }

    @Test
    void alreadyCompletedFutureStillWritesTheRealDto() {
        GoodsDomainService.ProductDetailResult detail = detailResult();
        when(application.queryProductDetailAsync(7L, 100L))
                .thenReturn(CompletableFuture.completedFuture(detail));

        assertNull(service.queryProductDetail(request()));
        assertTrue(RpcContext.getServerAttachment().isAsyncStarted());
        assertEquals(100L, ((ProductDetailDTO) responseFuture().join()).getSpuId());
    }

    @Test
    void completionWrappersDoNotHideAppExceptionFromTheProviderFilter() {
        AppException failure = new AppException(ResponseCode.INVALID_PARAMETER.getCode(),
                ResponseCode.INVALID_PARAMETER.getInfo(), ResponseCode.INVALID_PARAMETER.getCategory());
        when(application.queryProductDetailAsync(7L, 100L)).thenReturn(
                CompletableFuture.failedFuture(new CompletionException(new CompletionException(failure))));

        service.queryProductDetail(request());

        assertSame(failure, assertThrows(CompletionException.class, () -> responseFuture().join()).getCause());
    }

    @Test
    void synchronousValidationFailureStillUsesTheNormalExceptionPath() {
        IllegalArgumentException failure = new IllegalArgumentException("invalid product");
        when(application.queryProductDetailAsync(7L, 100L)).thenThrow(failure);

        assertSame(failure, assertThrows(IllegalArgumentException.class,
                () -> service.queryProductDetail(request())));
        assertFalse(RpcContext.getServerAttachment().isAsyncStarted());
    }

    @Test
    void mappingFailureCompletesTheRpcExceptionallyInsteadOfLeavingItWaiting() {
        when(application.queryProductDetailAsync(7L, 100L)).thenReturn(
                CompletableFuture.completedFuture(new GoodsDomainService.ProductDetailResult(
                        null, null, null, java.util.Map.of(), true, 0L, java.util.List.of(), true)));

        assertNull(service.queryProductDetail(request()));

        assertInstanceOf(NullPointerException.class,
                assertThrows(CompletionException.class, () -> responseFuture().join()).getCause());
    }

    private GoodsDomainService.ProductDetailResult detailResult() {
        return new GoodsDomainService.ProductDetailResult(Spu.builder().id(100L).build(),
                null, null, java.util.Map.of(), true, 0L, java.util.List.of(), true);
    }

    private ProductDetailRequestDTO request() {
        return ProductDetailRequestDTO.builder().spuId(100L).build();
    }

    private CompletableFuture<Object> responseFuture() {
        return ((AsyncContextImpl) RpcContext.getServerAttachment().getAsyncContext()).getInternalFuture();
    }
}
