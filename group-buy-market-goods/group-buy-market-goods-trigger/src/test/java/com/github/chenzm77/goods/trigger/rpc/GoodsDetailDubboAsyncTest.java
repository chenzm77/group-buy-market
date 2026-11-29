package com.github.chenzm77.goods.trigger.rpc;

import com.github.chenzm77.common.enums.ErrorCategory;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.goods.api.IGoodsService;
import com.github.chenzm77.goods.api.dto.CreateSpuCommandDTO;
import com.github.chenzm77.goods.api.dto.ProductDetailDTO;
import com.github.chenzm77.goods.api.dto.ProductDetailRequestDTO;
import com.github.chenzm77.goods.app.service.GoodsApplicationService;
import com.github.chenzm77.goods.trigger.context.RpcUserContext;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Scope;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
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
import org.apache.dubbo.rpc.service.GenericService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 使用真实 TCP 验证 Future 契约。加 Agent 时检查 Server Span 的生命周期。 */
class GoodsDetailDubboAsyncTest {
    @Test
    void futureContractReturnsDtoToTypedAndGenericClients() throws Exception {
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
        ReferenceConfig<GenericService> genericReference = new ReferenceConfig<>(consumerModel.getDefaultModule());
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

            // 强类型调用直接获得尚未完成的 Future。
            PendingQuery asynchronous = new PendingQuery();
            nextQuery.set(asynchronous);
            Span requestSpan = GlobalOpenTelemetry.getTracer("goods-async-test")
                    .spanBuilder("goods-detail-async-test").startSpan();
            try {
                CompletableFuture<ProductDetailDTO> response;
                try (Scope scope = requestSpan.makeCurrent()) {
                    response = client.queryProductDetail(request());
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
                    assertTrue(server.isRecording(), "Future 尚未完成，Server Span 应继续记录");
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

            // Order 在同步防腐层显式等待结果。
            PendingQuery synchronous = new PendingQuery();
            nextQuery.set(synchronous);
            try (var executor = Executors.newSingleThreadExecutor()) {
                var response = executor.submit(() -> client.queryProductDetail(request()).join());
                assertTrue(synchronous.received.await(3, TimeUnit.SECONDS));
                assertFalse(response.isDone());
                synchronous.result.complete(expected);
                assertEquals(5L, response.get(3, TimeUnit.SECONDS).getSales());
            }

            // 调用返回前已经完成的 Future 同样回传 DTO。
            PendingQuery completed = new PendingQuery();
            completed.result.complete(expected);
            nextQuery.set(completed);
            assertEquals(100L, client.queryProductDetail(request()).get(3, TimeUnit.SECONDS).getSpuId());

            // 模拟网关同步泛化调用，响应值仍是 DTO 字段。
            genericReference.setInterface(IGoodsService.class.getName());
            genericReference.setGeneric("true");
            genericReference.setInjvm(false);
            genericReference.setRetries(0);
            genericReference.setTimeout(5000);
            genericReference.setUrl(service.getExportedUrls().getFirst().toFullString());
            GenericService genericClient = genericReference.get();
            PendingQuery generic = new PendingQuery();
            nextQuery.set(generic);
            try (var executor = Executors.newSingleThreadExecutor()) {
                var response = executor.submit(() -> genericClient.$invoke("queryProductDetail",
                        new String[]{ProductDetailRequestDTO.class.getName()},
                        new Object[]{Map.of("spuId", 100L)}));
                assertTrue(generic.received.await(3, TimeUnit.SECONDS));
                assertFalse(response.isDone());
                generic.result.complete(expected);
                var detail = assertInstanceOf(Map.class, response.get(3, TimeUnit.SECONDS));
                assertEquals(100L, detail.get("spuId"));
                assertEquals(5L, detail.get("sales"));
            }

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

            // 异步业务异常穿过网络后，Future 保留 AppException 作为失败原因。
            PendingQuery rejected = new PendingQuery();
            nextQuery.set(rejected);
            CompletableFuture<ProductDetailDTO> rejectedResponse = client.queryProductDetail(request());
            assertTrue(rejected.received.await(3, TimeUnit.SECONDS));
            rejected.result.completeExceptionally(
                    new CompletionException(new AppException("TEST_NOT_FOUND", "商品不存在", ErrorCategory.NOT_FOUND)));
            AppException error = assertInstanceOf(AppException.class,
                    assertThrows(CompletionException.class, rejectedResponse::join).getCause());
            assertEquals("TEST_NOT_FOUND", error.getCode());
            assertEquals(ErrorCategory.NOT_FOUND, error.getCategory());
        } finally {
            RpcContext.removeContext();
            genericReference.destroy();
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
