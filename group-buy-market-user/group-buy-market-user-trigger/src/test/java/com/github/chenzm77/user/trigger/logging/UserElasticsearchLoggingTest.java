package com.github.chenzm77.user.trigger.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.core.status.Status;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.logback.LogbackLoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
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
@ExtendWith(OutputCaptureExtension.class)
class UserElasticsearchLoggingTest {
    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
    private static final String SPAN_ID = "00f067aa0ba902b7";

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
    void consoleReadsOtelMdcKeysAndDoesNotFallBackToLegacyKeys(CapturedOutput output) {
        configure(false, Map.of());
        // 模拟 Agent 关联到日志事件的字段；本测试不验证 Agent 自身的注入机制。
        MDC.put("trace_id", TRACE_ID);
        MDC.put("span_id", SPAN_ID);
        MDC.put("traceId", "legacy-trace-must-not-be-used");
        MDC.put("spanId", "legacy-span-must-not-be-used");
        context.getLogger("sample.trace").info("inside traced operation");
        MDC.clear();
        context.getLogger("sample.trace").info("outside traced operation");

        assertThat(output.getOut())
                .contains("[traceId=" + TRACE_ID + " spanId=" + SPAN_ID + "] - inside traced operation")
                .contains("[traceId= spanId=] - outside traced operation")
                .doesNotContain("legacy-trace-must-not-be-used", "legacy-span-must-not-be-used");
        assertNoConfigurationErrors();
    }

    @Test
    void profileSendsRealBulkJsonWithMappedFieldsAndWhitelistedMdc() throws Exception {
        startEndpoint(200, "{\"errors\":false,\"items\":[]}");
        configure(true, Map.of());
        MDC.put("trace_id", TRACE_ID);
        MDC.put("span_id", SPAN_ID);
        MDC.put("traceId", "legacy-trace-must-not-be-used");
        MDC.put("spanId", "legacy-span-must-not-be-used");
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
        assertThat(document.get("traceId").asText()).isEqualTo(TRACE_ID);
        assertThat(document.get("spanId").asText()).isEqualTo(SPAN_ID);
        assertThat(document.has("trace_id")).isFalse();
        assertThat(document.has("span_id")).isFalse();
        assertThat(document.get("requestId").asText()).isEqualTo("request-456");
        assertThat(document.has("authorization")).isFalse();
        assertNoConfigurationErrors();
    }

    @Test
    void untracedLogsDoNotWriteTraceFieldsEvenWhenLegacyMdcKeysExist() throws Exception {
        startEndpoint(200, "{\"errors\":false}");
        configure(true, Map.of());
        MDC.put("traceId", "legacy-trace-must-not-be-used");
        MDC.put("spanId", "legacy-span-must-not-be-used");
        context.getLogger("sample.untraced").info("no current trace context");
        MDC.clear();

        JsonNode document = mapper.readTree(takeRequest().body.strip().split("\n")[1]);
        assertThat(document.has("traceId")).isFalse();
        assertThat(document.has("spanId")).isFalse();
        assertThat(document.has("trace_id")).isFalse();
        assertThat(document.has("span_id")).isFalse();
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

    @ParameterizedTest
    @ValueSource(strings = {"user", "auth", "goods", "inventory", "groupbuy", "order",
            "payment", "fulfillment", "refund", "search", "marketing", "media"})
    void everyServiceDefaultsToConsoleOnly(String service) {
        configure(false, Map.of(), service);
        Logger root = context.getLogger(Logger.ROOT_LOGGER_NAME);
        assertThat(root.getLevel()).isEqualTo(Level.INFO);
        assertThat(root.getAppender("STDOUT")).isNotNull();
        assertThat(root.getAppender("ELASTIC")).isNull();
        assertNoConfigurationErrors();
    }

    @ParameterizedTest
    @ValueSource(strings = {"user", "auth", "goods", "inventory", "groupbuy", "order",
            "payment", "fulfillment", "refund", "search", "marketing", "media"})
    void everyServiceExportsFourLevelsAndTraceFieldsWithoutSensitiveMdc(String service) throws Exception {
        startEndpoint(200, "{\"errors\":false}");
        configure(true, Map.of(), service);
        Logger logger = context.getLogger("sample.levels");
        logger.setLevel(Level.DEBUG);
        MDC.put("trace_id", TRACE_ID);
        MDC.put("span_id", SPAN_ID);
        MDC.put("authorization", "secret-must-not-be-exported");
        logger.debug("diagnostic summary");
        logger.info("normal event");
        logger.warn("recoverable failure");
        logger.error("system failure", new IllegalStateException("sample-only"));
        MDC.clear();

        List<JsonNode> documents = new ArrayList<>();
        while (documents.size() < 4) {
            String[] lines = takeRequest().body.strip().split("\n");
            assertThat(lines.length % 2).isZero();
            for (int i = 0; i < lines.length; i += 2) {
                assertThat(mapper.readTree(lines[i]).get("index").get("_index").asText())
                        .startsWith("gbm-app-logs-");
                documents.add(mapper.readTree(lines[i + 1]));
            }
        }
        assertThat(documents).hasSize(4);
        assertThat(documents).extracting(doc -> doc.get("level").asText())
                .containsExactly("DEBUG", "INFO", "WARN", "ERROR");
        for (JsonNode document : documents) {
            assertThat(document.get("serviceName").asText()).isEqualTo("group-buy-market-" + service);
            assertThat(document.get("traceId").asText()).isEqualTo(TRACE_ID);
            assertThat(document.get("spanId").asText()).isEqualTo(SPAN_ID);
            assertThat(document.toString()).doesNotContain("secret-must-not-be-exported", "authorization");
        }
        assertThat(documents.get(3).get("stack_trace").asText()).contains("sample-only");
        assertNoConfigurationErrors();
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
        configure(enabled, overrides, "user");
    }

    private void configure(boolean enabled, Map<String, Object> overrides, String service) {
        StandardEnvironment environment = new StandardEnvironment();
        if (enabled) environment.setActiveProfiles("es-logs");
        environment.getPropertySources().addFirst(new MapPropertySource("logging-test", Map.of(
                "spring.application.name", "group-buy-market-" + service,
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
        loggingSystem.initialize(new LoggingInitializationContext(environment), serviceLogback(service).toUri().toString(), null);
        context = (LoggerContext) LoggerFactory.getILoggerFactory();
    }

    private Path serviceLogback(String service) {
        Path root = Path.of("").toAbsolutePath();
        while (root != null && !Files.isDirectory(root.resolve("deploy/nacos"))) root = root.getParent();
        assertThat(root).as("repository root containing deploy/nacos").isNotNull();
        Path configuration = root.resolve("group-buy-market-" + service)
                .resolve("group-buy-market-" + service + "-trigger/src/main/resources/logback-spring.xml");
        assertThat(configuration).isRegularFile();
        return configuration;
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
