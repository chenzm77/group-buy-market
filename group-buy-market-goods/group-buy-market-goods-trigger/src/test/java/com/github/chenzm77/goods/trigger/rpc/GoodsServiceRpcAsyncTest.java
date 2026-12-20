package com.github.chenzm77.goods.trigger.rpc;

import com.github.chenzm77.goods.api.dto.ProductDetailDTO;
import com.github.chenzm77.goods.api.dto.ProductDetailRequestDTO;
import com.github.chenzm77.goods.app.service.GoodsApplicationService;
import com.github.chenzm77.goods.trigger.context.RpcUserContext;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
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
    void returnsApplicationFutureOnCallingThreadWithTrustedUserAndTrace() throws Exception {
        ProductDetailRequestDTO request = ProductDetailRequestDTO.builder().spuId(100L).build();
        CompletableFuture<ProductDetailDTO> pending = new CompletableFuture<>();
        Thread caller = Thread.currentThread();
        ContextKey<String> trace = ContextKey.named("request");
        when(application.queryProductDetailAsync(7L, request)).thenAnswer(invocation -> {
            assertSame(caller, Thread.currentThread());
            assertEquals("7", RpcContext.getServerAttachment().getAttachment(RpcUserContext.USER_ID));
            assertEquals("request-A", Context.current().get(trace));
            return pending;
        });
        CompletableFuture<ProductDetailDTO> response;
        try (var scope = Context.current().with(trace, "request-A").makeCurrent()) {
            response = service.queryProductDetail(request);
        }
        RpcContext.removeContext();
        assertSame(pending, response);
        assertFalse(response.isDone());
        ProductDetailDTO expected = ProductDetailDTO.builder().spuId(100L).build();
        pending.complete(expected);
        assertSame(expected, response.get(2, TimeUnit.SECONDS));
    }

    @Test
    void applicationFailureIsPreservedInTheResult() {
        ProductDetailRequestDTO request = ProductDetailRequestDTO.builder().spuId(100L).build();
        IllegalArgumentException failure = new IllegalArgumentException("invalid product");
        when(application.queryProductDetailAsync(7L, request)).thenThrow(failure);

        assertSame(failure, assertThrows(CompletionException.class,
                () -> service.queryProductDetail(request).join()).getCause());
    }
}
