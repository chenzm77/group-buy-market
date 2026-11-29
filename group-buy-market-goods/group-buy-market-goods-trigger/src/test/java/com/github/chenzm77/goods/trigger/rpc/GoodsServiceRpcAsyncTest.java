package com.github.chenzm77.goods.trigger.rpc;

import com.github.chenzm77.goods.api.dto.ProductDetailDTO;
import com.github.chenzm77.goods.api.dto.ProductDetailRequestDTO;
import com.github.chenzm77.goods.app.service.GoodsApplicationService;
import com.github.chenzm77.goods.trigger.context.RpcUserContext;
import java.util.concurrent.CompletableFuture;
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
    void returnsApplicationFutureWithTrustedUserIdentity() {
        ProductDetailRequestDTO request = ProductDetailRequestDTO.builder().spuId(100L).build();
        CompletableFuture<ProductDetailDTO> pending = new CompletableFuture<>();
        when(application.queryProductDetailAsync(7L, request)).thenReturn(pending);

        assertSame(pending, service.queryProductDetail(request));
        assertFalse(pending.isDone());
    }

    @Test
    void synchronousValidationFailureStillUsesTheNormalExceptionPath() {
        ProductDetailRequestDTO request = ProductDetailRequestDTO.builder().spuId(100L).build();
        IllegalArgumentException failure = new IllegalArgumentException("invalid product");
        when(application.queryProductDetailAsync(7L, request)).thenThrow(failure);

        assertSame(failure, assertThrows(IllegalArgumentException.class,
                () -> service.queryProductDetail(request)));
    }
}
