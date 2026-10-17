package com.github.chenzm77.user.trigger.logging;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.core.status.Status;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.logback.LogbackLoggingSystem;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** 加载真正的 logback-spring.xml，用本机 HTTP 端点检查真实 Appender，不启动业务或 ES。 */
class UserElasticsearchLoggingTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final BlockingQueue<BulkRequest> requests = new LinkedBlockingQueue<>();
    private final AtomicInteger requestCount = new AtomicInteger();
    private final CountDownLatch responseGate = new CountDownLatch(1);
    private boolean delayResponse;
    private HttpServer server;
    private LogbackLoggingSystem loggingSystem;
    private LoggerContext context;

    @AfterEach
    void close() {
        MDC.clear();
        responseGate.countDown();
        if (context != null) context.stop();
        if (server != null) server.stop(0);
        if (loggingSystem != null) {
            loggingSystem.cleanUp();
            // 恢复普通控制台配置，避免影响同一测试进程内的其他测试。
            loggingSystem.beforeInitialize();
            loggingSystem.initialize(new LoggingInitializationContext(new StandardEnvironment()),
                    "classpath:logback-spring.xml", null);
        }
    }

    @Test
    void ordinaryDevelopmentOnlyUsesConsole() {
        configure(false, Map.of());
        Logger root = context.getLogger(Logger.ROOT_LOGGER_NAME);
        assertThat(root.getAppender("STDOUT")).isNotNull();
        assertThat(root.getAppender("ELASTIC")).isNull();
        assertNoConfigurationErrors();
    }

    @Test
    void profileSendsRealBulkJsonWithMappedFieldsAndWhitelistedMdc() throws Exception {
        startEndpoint(200, "{\"errors\":false,\"items\":[]}");
        configure(true, Map.of());
        MDC.put("traceId", "trace-123");
        MDC.put("requestId", "request-456");
        MDC.put("authorization", "must-not-be-exported");
        context.getLogger("sample.order").info("中文日志：{}\n下一行", "hello");
        MDC.clear();

        BulkRequest request = takeRequest();
        String[] lines = request.body.strip().split("\n");
        assertThat(lines).hasSize(2);
        JsonNode action = mapper.readTree(lines[0]).get("index");
        JsonNode document = mapper.readTree(lines[1]);
        String date = DateTimeFormatter.ofPattern("yyyy.MM.dd").withZone(ZoneOffset.UTC)
                .format(Instant.parse(document.get("@timestamp").asText()));
        assertThat(action.get("_index").asText()).isEqualTo("gbm-app-logs-" + date);
        assertThat(action.has("_type")).isFalse();
        assertThat(request.contentType).isEqualTo("application/x-ndjson");
        assertThat(document.get("serviceName").asText()).isEqualTo("group-buy-market-user");
        assertThat(document.get("environment").asText()).isEqualTo("test");
        assertThat(document.get("level").asText()).isEqualTo("INFO");
        assertThat(document.get("logger_name").asText()).isEqualTo("sample.order");
        assertThat(document.get("thread_name").asText()).isNotBlank();
        assertThat(document.get("message").asText()).isEqualTo("中文日志：hello\n下一行");
        assertThat(document.get("traceId").asText()).isEqualTo("trace-123");
        assertThat(document.get("requestId").asText()).isEqualTo("request-456");
        assertThat(document.has("authorization")).isFalse();
        assertNoConfigurationErrors();
    }

    @Test
    void exceptionIsOneJsonDocumentWithSeparateStackTrace() throws Exception {
        startEndpoint(200, "{\"errors\":false}");
        configure(true, Map.of());
        context.getLogger("sample.failure").error("处理失败", new IllegalStateException("sample-error"));
        String[] lines = takeRequest().body.strip().split("\n");
        assertThat(lines).hasSize(2);
        JsonNode document = mapper.readTree(lines[1]);
        assertThat(document.get("level").asText()).isEqualTo("ERROR");
        assertThat(document.get("stack_trace").asText()).contains("IllegalStateException", "sample-error");
        assertNoConfigurationErrors();
    }

    @Test
    void credentialsAreTakenFromConfiguration() throws Exception {
        startEndpoint(200, "{\"errors\":false}");
        configure(true, Map.of("logging.elasticsearch.username", "log-writer",
                "logging.elasticsearch.password", "test-password"));
        context.getLogger("sample.auth").info("authentication sample");
        BulkRequest request = takeRequest();
        assertThat(request.authorization).isEqualTo("Basic " + Base64.getEncoder()
                .encodeToString("log-writer:test-password".getBytes(StandardCharsets.UTF_8)));
        assertThat(request.body).doesNotContain("test-password");
        assertNoConfigurationErrors();
    }

    @Test
    void businessLoggingDoesNotWaitForHttpResponse() throws Exception {
        delayResponse = true;
        startEndpoint(200, "{\"errors\":false}");
        configure(true, Map.of());
        CompletableFuture.runAsync(() -> context.getLogger("sample.async").info("async sample"))
                .get(1, TimeUnit.SECONDS);
        takeRequest();
        // ES 端仍没有响应，打印日志的调用已经返回。
        assertThat(responseGate.getCount()).isEqualTo(1);
        responseGate.countDown();
    }

    @Test
    void http200WithPermanentItemFailureIsNotBlindlyRetried() throws Exception {
        startEndpoint(200, "{\"errors\":true,\"items\":[{\"index\":{\"status\":400,"
                + "\"error\":{\"type\":\"mapper_parsing_exception\"}}}]}");
        configure(true, Map.of());
        context.getLogger("sample.mapping").info("bad document");
        takeRequest();
        await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(
                context.getStatusManager().getCopyOfStatusList())
                .anyMatch(status -> status.getMessage().contains("Dropping one log event")));
        Thread.sleep(400);
        assertThat(requestCount.get()).isEqualTo(1);
    }

    @Test
    void idleRetryBudgetStopsRequestsAfterTwoAttemptsOnEsFailure() throws Exception {
        startEndpoint(503, "{\"error\":\"temporarily unavailable\"}");
        configure(true, Map.of());
        context.getLogger("sample.unavailable").info("ES unavailable");
        takeRequest();
        await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(requestCount.get()).isEqualTo(2));
        Thread.sleep(400);
        assertThat(requestCount.get()).isEqualTo(2);
        assertThat(context.getLogger(Logger.ROOT_LOGGER_NAME).getAppender("STDOUT").isStarted()).isTrue();
    }

    private void startEndpoint(int status, String response) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/_bulk", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requestCount.incrementAndGet();
            requests.offer(new BulkRequest(body, exchange.getRequestHeaders().getFirst("Content-Type"),
                    exchange.getRequestHeaders().getFirst("Authorization")));
            if (delayResponse) {
                try {
                    responseGate.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    private void configure(boolean enabled, Map<String, Object> overrides) {
        StandardEnvironment environment = new StandardEnvironment();
        if (enabled) environment.setActiveProfiles("es-logs");
        environment.getPropertySources().addFirst(new MapPropertySource("logging-test", Map.of(
                "spring.application.name", "group-buy-market-user",
                "logging.elasticsearch.environment", "test",
                "logging.elasticsearch.url", server == null ? "http://127.0.0.1:1/_bulk"
                        : "http://127.0.0.1:" + server.getAddress().getPort() + "/_bulk",
                "logging.elasticsearch.username", "",
                "logging.elasticsearch.password", "")));
        environment.getPropertySources().addFirst(new MapPropertySource("overrides", overrides));
        loggingSystem = new LogbackLoggingSystem(getClass().getClassLoader());
        // 同一个 JVM 会复用全局 LoggerContext；先清掉上一轮的 Boot 初始化标记。
        loggingSystem.cleanUp();
        loggingSystem.beforeInitialize();
        loggingSystem.initialize(new LoggingInitializationContext(environment), "classpath:logback-spring.xml", null);
        context = (LoggerContext) LoggerFactory.getILoggerFactory();
    }

    private BulkRequest takeRequest() throws InterruptedException {
        BulkRequest request = requests.poll(5, TimeUnit.SECONDS);
        assertThat(request).as("real Appender should send a Bulk request").isNotNull();
        return request;
    }

    private void assertNoConfigurationErrors() {
        assertThat(context.getStatusManager().getCopyOfStatusList())
                .noneMatch(status -> status.getLevel() >= Status.ERROR);
    }

    private static final class BulkRequest {
        private final String body;
        private final String contentType;
        private final String authorization;

        private BulkRequest(String body, String contentType, String authorization) {
            this.body = body;
            this.contentType = contentType;
            this.authorization = authorization;
        }
    }
}
