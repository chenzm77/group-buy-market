package com.github.chenzm77.goods.trigger.rpc;

import com.github.chenzm77.common.enums.ErrorCategory;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.goods.api.v1_0_0.IGoodsService;
import com.github.chenzm77.goods.api.v1_0_0.dto.CreateSpuCommandDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.ProductDetailDTO;
import com.github.chenzm77.goods.api.v1_0_0.dto.ProductDetailRequestDTO;
import com.github.chenzm77.goods.app.service.GoodsApplicationService;
import com.github.chenzm77.goods.trigger.context.RpcUserContext;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Scope;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.dubbo.config.ApplicationConfig;
import org.apache.dubbo.config.ProtocolConfig;
import org.apache.dubbo.config.ReferenceConfig;
import org.apache.dubbo.config.RegistryConfig;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.config.annotation.DubboService;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcContext;
import org.apache.dubbo.rpc.model.FrameworkModel;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 使用真实 TCP 和 DTO 契约；加 Agent 运行时同时检查异步 Server Span 的生命周期。 */
class GoodsDetailDubboAsyncTest {
    @Test
    void dtoContractSupportsAsyncProviderAndBothKindsOfConsumer() throws Exception {
        GoodsApplicationService application = mock(GoodsApplicationService.class);
        GoodsServiceRpc rpc = new GoodsServiceRpc();
        ReflectionTestUtils.setField(rpc, "goodsApplicationService", application);
        ReflectionTestUtils.setField(rpc, "rpcUserContext", new RpcUserContext());
        AtomicReference<PendingQuery> nextQuery = new AtomicReference<>();
        when(application.queryProductDetailAsync(nullable(Long.class), eq(ProductDetailRequestDTO.builder().spuId(100L).build()))).thenAnswer(invocation -> {
            PendingQuery query = nextQuery.get();
            query.serverSpan.set(Span.current());
            query.received.countDown();
            return query.result;
        });

        FrameworkModel framework = new FrameworkModel();
        var providerModel = framework.newApplication();
        var consumerModel = framework.newApplication();
        ServiceConfig<IGoodsService> service = new ServiceConfig<>(providerModel.getDefaultModule());
        ReferenceConfig<IGoodsService> reference = new ReferenceConfig<>(consumerModel.getDefaultModule());
        try {
            service.setApplication(applicationConfig("goods-async-test-provider"));
            service.setRegistry(new RegistryConfig("N/A"));
            ProtocolConfig protocol = new ProtocolConfig("dubbo", -1);
            protocol.setHost("127.0.0.1");
            service.setProtocol(protocol);
            service.setScope("remote");
            service.setInterface(IGoodsService.class);
            service.setVersion("1.0.0");
            service.setFilter(String.join(",", GoodsServiceRpc.class.getAnnotation(DubboService.class).filter()));
            service.setRef(rpc);
            service.export();

            reference.setApplication(applicationConfig("goods-async-test-consumer"));
            reference.setInterface(IGoodsService.class);
            reference.setInjvm(false);
            reference.setRetries(0);
            reference.setTimeout(5000);
            consumerModel.getDefaultModule().getExtensionLoader(Filter.class)
                    .addExtension("testClientSpan", ClientSpanProbe.class);
            reference.setFilter("testClientSpan");
            reference.setUrl(service.getExportedUrls().getFirst().toFullString());
            IGoodsService client = reference.get();
            ProductDetailDTO expected = ProductDetailDTO.builder().spuId(100L).sales(5L).build();

            // 调用方选择异步，API 方法仍声明 DTO。
            PendingQuery asynchronous = new PendingQuery();
            nextQuery.set(asynchronous);
            Span requestSpan = GlobalOpenTelemetry.getTracer("goods-async-test")
                    .spanBuilder("goods-detail-async-test").startSpan();
            try {
                CompletableFuture<ProductDetailDTO> response;
                try (Scope scope = requestSpan.makeCurrent()) {
                    response = RpcContext.getServiceContext().asyncCall(() -> client.queryProductDetail(request()));
                }
                assertTrue(asynchronous.received.await(3, TimeUnit.SECONDS));
                assertFalse(response.isDone());
                if (Boolean.getBoolean("goods.test.require-agent")) {
                    Span server = asynchronous.serverSpan.get();
                    assertTrue(server.getSpanContext().isValid(), "测试要求真实 Agent 生成 Server Span");
                    assertEquals(requestSpan.getSpanContext().getTraceId(), server.getSpanContext().getTraceId());
                    assertNotEquals(requestSpan.getSpanContext().getSpanId(), server.getSpanContext().getSpanId());
                    // 方法早已返回，但结果仍未完成，Server Span 必须继续计时。
                    Thread.sleep(150);
                    assertTrue(server.isRecording(), "AsyncContext 尚未写回，Server Span 不应提前结束");
                    Span clientSpan = ClientSpanProbe.current.get();
                    assertTrue(clientSpan.getSpanContext().isValid());
                    assertEquals(requestSpan.getSpanContext().getTraceId(), clientSpan.getSpanContext().getTraceId());
                    assertTrue(clientSpan.isRecording(), "Agent 的 Client Span 应等待异步 RPC 完成");
                }
                asynchronous.result.complete(expected);
                assertEquals(100L, response.get(3, TimeUnit.SECONDS).getSpuId());
                if (Boolean.getBoolean("goods.test.require-agent")) {
                    assertFalse(asynchronous.serverSpan.get().isRecording(), "结果写回后应结束 Server Span");
                    // Agent 的完成回调与业务回调不保证先后顺序，允许它完成收尾。
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                    while (ClientSpanProbe.current.get().isRecording() && System.nanoTime() < deadline) {
                        Thread.sleep(10);
                    }
                    assertFalse(ClientSpanProbe.current.get().isRecording());
                }
            } finally {
                requestSpan.end();
            }

            // Order 一类同步调用方继续直接拿 DTO，不会看到服务端的 null 占位返回。
            PendingQuery synchronous = new PendingQuery();
            nextQuery.set(synchronous);
            try (var executor = Executors.newSingleThreadExecutor()) {
                var response = executor.submit(() -> client.queryProductDetail(request()));
                assertTrue(synchronous.received.await(3, TimeUnit.SECONDS));
                assertFalse(response.isDone());
                synchronous.result.complete(expected);
                assertEquals(5L, response.get(3, TimeUnit.SECONDS).getSales());
            }

            // 下游已完成时也必须写回 DTO，不能把方法中的 null 占位值发给调用方。
            PendingQuery completed = new PendingQuery();
            completed.result.complete(expected);
            nextQuery.set(completed);
            assertEquals(100L, client.queryProductDetail(request()).getSpuId());

            // 同一个 Dubbo Service 的其他同步方法仍按原方式执行和结束追踪。
            AtomicReference<Span> synchronousSpan = new AtomicReference<>();
            when(application.createSpu(any(CreateSpuCommandDTO.class))).thenAnswer(invocation -> {
                synchronousSpan.set(Span.current());
                return 101L;
            });
            assertEquals(101L, client.createSpu(new CreateSpuCommandDTO()));
            if (Boolean.getBoolean("goods.test.require-agent")) {
                assertTrue(synchronousSpan.get().getSpanContext().isValid());
                assertFalse(synchronousSpan.get().isRecording());
            }

            // 异步业务异常穿过网络后，原来的同步调用方仍能直接 catch AppException。
            PendingQuery rejected = new PendingQuery();
            nextQuery.set(rejected);
            try (var executor = Executors.newSingleThreadExecutor()) {
                var response = executor.submit(() -> {
                    try {
                        client.queryProductDetail(request());
                        fail("should throw AppException");
                        return null;
                    } catch (AppException error) {
                        return error;
                    }
                });
                assertTrue(rejected.received.await(3, TimeUnit.SECONDS));
                rejected.result.completeExceptionally(
                        new AppException("TEST_NOT_FOUND", "商品不存在", ErrorCategory.NOT_FOUND));
                AppException error = response.get(3, TimeUnit.SECONDS);
                assertEquals("TEST_NOT_FOUND", error.getCode());
                assertEquals(ErrorCategory.NOT_FOUND, error.getCategory());
            }
        } finally {
            RpcContext.removeContext();
            reference.destroy();
            service.unexport();
            framework.destroy();
        }
    }

    private ApplicationConfig applicationConfig(String name) {
        ApplicationConfig config = new ApplicationConfig(name);
        config.setQosEnable(false);
        return config;
    }

    private ProductDetailRequestDTO request() {
        return ProductDetailRequestDTO.builder().spuId(100L).build();
    }

    private static class PendingQuery {
        private final CompletableFuture<ProductDetailDTO> result = new CompletableFuture<>();
        private final CountDownLatch received = new CountDownLatch(1);
        private final AtomicReference<Span> serverSpan = new AtomicReference<>();
    }

    /** 测试探针位于 Agent 客户端 Filter 内部，只观察其创建的 Span，不管理它。 */
    public static class ClientSpanProbe implements Filter {
        private static final AtomicReference<Span> current = new AtomicReference<>();

        @Override
        public Result invoke(Invoker<?> invoker, Invocation invocation) {
            current.set(Span.current());
            return invoker.invoke(invocation);
        }
    }
}
