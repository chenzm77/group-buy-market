package com.github.chenzm77.order.trigger.observability;

import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import com.github.chenzm77.common.enums.ErrorCategory;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.order.api.dto.CreateOrderCommandDTO;
import com.github.chenzm77.order.app.model.result.CreateOrderResult;
import com.github.chenzm77.order.app.service.OrderApplicationService;
import com.github.chenzm77.order.trigger.context.RpcUserContext;
import com.github.chenzm77.order.trigger.rpc.OrderServiceRpc;
import com.github.chenzm77.order.types.enums.ResponseCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** 真实 Agent + API 桥接 + Prometheus HTTP 端点；只 mock 业务，不启动外部依赖。 */
@EnabledIfSystemProperty(named = "order.otel.metrics.smoke", matches = "true")
class OrderCreationMetricsAgentSmokeTest {

    @Test
    @Timeout(40)
    void agentExportsAllThreeMetricsForConcurrentSuccessAndEveryFailurePath() throws Exception {
        FlowRuleManager.loadRules(List.of());
        CountDownLatch entered = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            OrderApplicationService application = mock(OrderApplicationService.class);
            RpcUserContext users = mock(RpcUserContext.class);
            CreateOrderResult response = CreateOrderResult.builder().orderId(101L).build();
            when(users.getUserIdRequired()).thenReturn(7L);
            when(application.createOrder(any(), eq(7L))).thenAnswer(invocation -> {
                entered.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("测试等待释放超时");
                }
                return response;
            });
            context.getBeanFactory().registerSingleton("orderApplicationService", application);
            context.getBeanFactory().registerSingleton("rpcUserContext", users);
            context.register(OrderCreationMetrics.class, OrderServiceRpc.class);
            context.refresh();
            OrderServiceRpc rpc = context.getBean(OrderServiceRpc.class);
            CreateOrderCommandDTO request = new CreateOrderCommandDTO();

            var first = executor.submit(() -> rpc.createOrder(request));
            var second = executor.submit(() -> rpc.createOrder(request));
            assertTrue(entered.await(10, TimeUnit.SECONDS));
            String active = scrape();
            assertEquals(2.0, sample(active, "order_creation_requests_total"));
            assertEquals(2.0, sample(active, "order_creation_in_flight"));

            release.countDown();
            assertEquals(101L, first.get(10, TimeUnit.SECONDS).getOrderId());
            assertEquals(101L, second.get(10, TimeUnit.SECONDS).getOrderId());
            assertFinished(2);

            AppException businessFailure = new AppException("STOCK_TEST", "库存不足", ErrorCategory.CONFLICT);
            when(application.createOrder(any(), eq(7L))).thenThrow(businessFailure);
            assertSame(businessFailure, assertThrows(AppException.class, () -> rpc.createOrder(request)));
            assertFinished(3);

            FlowRule rule = new FlowRule(OrderServiceRpc.CREATE_ORDER_RESOURCE);
            rule.setGrade(RuleConstant.FLOW_GRADE_QPS);
            rule.setCount(0);
            FlowRuleManager.loadRules(List.of(rule));
            AppException blocked = assertThrows(AppException.class, () -> rpc.createOrder(request));
            assertEquals(ResponseCode.ORDER_CREATION_RATE_LIMITED.getCode(), blocked.getCode());
            assertFinished(4);
            verify(application, times(3)).createOrder(any(), eq(7L));

            AppException identityFailure = new AppException("401", "未登录", ErrorCategory.UNAUTHENTICATED);
            when(users.getUserIdRequired()).thenThrow(identityFailure);
            assertSame(identityFailure, assertThrows(AppException.class, () -> rpc.createOrder(request)));
            assertFinished(5);
            verifyNoMoreInteractions(application);
        } finally {
            release.countDown();
            executor.shutdownNow();
            FlowRuleManager.loadRules(List.of());
        }
    }

    private void assertFinished(int expectedRequests) throws Exception {
        String body = scrape();
        assertEquals((double) expectedRequests, sample(body, "order_creation_requests_total"));
        assertEquals((double) expectedRequests, sample(body, "order_creation_duration_seconds_count"));
        assertEquals(0.0, sample(body, "order_creation_in_flight"));
        assertTrue(sample(body, "order_creation_duration_seconds_sum") > 0);
        assertTrue(body.lines().anyMatch(line -> line.startsWith("order_creation_duration_seconds_bucket{")
                && line.contains("le=\"0.005\"")), "Agent 应保留毫秒级直方图边界建议");
    }

    private String scrape() throws Exception {
        int port = Integer.getInteger("order.otel.metrics.port", 19465);
        HttpResponse<String> response = HttpClient.newHttpClient().send(HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/metrics"))
                .timeout(Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        return response.body();
    }

    private double sample(String body, String name) {
        String line = body.lines()
                .filter(value -> value.startsWith(name + "{") || value.startsWith(name + " "))
                .findFirst().orElseThrow(() -> new AssertionError("缺少指标 " + name + "\n" + body));
        return Double.parseDouble(line.substring(line.indexOf(' ') + 1).trim().split("\\s+")[0]);
    }
}
