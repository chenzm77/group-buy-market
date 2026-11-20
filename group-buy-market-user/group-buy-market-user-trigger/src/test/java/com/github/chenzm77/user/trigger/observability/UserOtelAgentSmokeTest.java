package com.github.chenzm77.user.trigger.observability;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.user.api.v1_0_0.IUserService;
import com.github.chenzm77.user.api.v1_0_0.dto.UserResponseDTO;
import com.github.chenzm77.user.app.user.UserApplicationService;
import com.github.chenzm77.user.domain.user.model.entity.UserEntity;
import com.github.chenzm77.user.domain.user.repository.IUserRepository;
import com.github.chenzm77.user.domain.user.service.impl.UserServiceImpl;
import com.github.chenzm77.user.trigger.rpc.UserServiceRpc;
import com.sun.net.httpserver.HttpServer;
import org.apache.dubbo.config.ApplicationConfig;
import org.apache.dubbo.config.ProtocolConfig;
import org.apache.dubbo.config.ReferenceConfig;
import org.apache.dubbo.config.RegistryConfig;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.rpc.RpcContext;
import org.apache.dubbo.rpc.model.FrameworkModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.slf4j.LoggerFactory;
import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.logback.LogbackLoggingSystem;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 通过 verify-user.ps1 单独运行：真实 -javaagent、真实 Dubbo TCP、真实 JVM Metrics。
 * 只替换数据库仓储和 OTLP 接收端；不启动真实业务依赖，不手动写 MDC，不初始化 SDK。
 */
@EnabledIfSystemProperty(named = "user.otel.agent.smoke", matches = "true")
class UserOtelAgentSmokeTest {
    @Test
    void agentPropagatesDubboContextCorrelatesBusinessLogsAndExportsMetrics() throws Exception {
        List<byte[]> otlpRequests = new CopyOnWriteArrayList<>();
        List<JsonNode> esDocuments = new CopyOnWriteArrayList<>();
        ObjectMapper mapper = new ObjectMapper();
        HttpServer receiver = HttpServer.create(new InetSocketAddress("127.0.0.1", 14318), 0);
        receiver.createContext("/v1/traces", exchange -> {
            otlpRequests.add(exchange.getRequestBody().readAllBytes());
            exchange.getResponseHeaders().set("Content-Type", "application/x-protobuf");
            // 空 protobuf 是合法的 ExportTraceServiceResponse。
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        receiver.createContext("/_bulk", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String[] lines = body.strip().split("\n");
            for (int i = 1; i < lines.length; i += 2) esDocuments.add(mapper.readTree(lines[i]));
            byte[] response = "{\"errors\":false}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        receiver.start();

        // 使用 User 真正的日志配置和 ES Appender，不用手动构造追踪字段。
        StandardEnvironment environment = new StandardEnvironment();
        environment.setActiveProfiles("es-logs");
        environment.getPropertySources().addFirst(new MapPropertySource("otel-smoke", Map.of(
                "spring.application.name", "group-buy-market-user",
                "logging.elasticsearch.url", "http://127.0.0.1:14318/_bulk")));
        LogbackLoggingSystem logging = new LogbackLoggingSystem(getClass().getClassLoader());
        logging.cleanUp();
        logging.beforeInitialize();
        logging.initialize(new LoggingInitializationContext(environment), "classpath:logback-spring.xml", null);

        AtomicReference<String> receivedTraceparent = new AtomicReference<>();
        UserServiceRpc rpc = new UserServiceRpc() {
            @Override
            public UserResponseDTO queryUserById(Long userId) {
                receivedTraceparent.set(RpcContext.getServerAttachment().getAttachment("traceparent"));
                return super.queryUserById(userId);
            }
        };
        IUserRepository repository = mock(IUserRepository.class);
        when(repository.queryUserById(101L)).thenReturn(UserEntity.builder().id(101L).status(1).build());
        UserServiceImpl domain = new UserServiceImpl();
        ReflectionTestUtils.setField(domain, "userRepository", repository);
        UserApplicationService application = new UserApplicationService();
        ReflectionTestUtils.setField(application, "userService", domain);
        ReflectionTestUtils.setField(rpc, "userApplicationService", application);

        Logger logger = (Logger) LoggerFactory.getLogger(UserServiceImpl.class);
        Level previousLevel = logger.getLevel();
        ListAppender<ILoggingEvent> events = new ListAppender<>() {
            @Override
            protected void append(ILoggingEvent event) {
                // 在业务线程上冻结日志事件的 MDC，让 Agent 在真实 Span 范围内注入。
                event.prepareForDeferredProcessing();
                super.append(event);
            }
        };
        events.start();
        logger.addAppender(events);
        logger.setLevel(Level.DEBUG);

        FrameworkModel framework = new FrameworkModel();
        ServiceConfig<IUserService> service = new ServiceConfig<>(framework.newApplication().getDefaultModule());
        ReferenceConfig<IUserService> reference = new ReferenceConfig<>(framework.newApplication().getDefaultModule());
        try {
            service.setApplication(new ApplicationConfig("user-otel-smoke-provider"));
            service.setRegistry(new RegistryConfig("N/A"));
            ProtocolConfig protocol = new ProtocolConfig("dubbo", -1);
            protocol.setHost("127.0.0.1");
            service.setProtocol(protocol);
            service.setScope("remote");
            service.setInterface(IUserService.class);
            service.setVersion("1.0.0");
            service.setRef(rpc);
            service.export();

            reference.setApplication(new ApplicationConfig("user-otel-smoke-consumer"));
            reference.setInterface(IUserService.class);
            reference.setVersion("1.0.0");
            reference.setInjvm(false);
            reference.setRetries(0);
            reference.setTimeout(5000);
            reference.setUrl(service.getExportedUrls().getFirst().toFullString());
            assertThat(reference.get().queryUserById(101L).getId()).isEqualTo(101L);

            ILoggingEvent event = events.list.stream()
                    .filter(item -> item.getFormattedMessage().equals("event=user.queried userId=101"))
                    .findFirst().orElseThrow();
            String traceId = event.getMDCPropertyMap().get("trace_id");
            String spanId = event.getMDCPropertyMap().get("span_id");
            assertThat(traceId).matches("[0-9a-f]{32}").isNotEqualTo("0".repeat(32));
            assertThat(spanId).matches("[0-9a-f]{16}").isNotEqualTo("0".repeat(16));
            assertThat(receivedTraceparent.get()).startsWith("00-" + traceId + "-");
            assertThat(receivedTraceparent.get().split("-")[2]).isNotEqualTo(spanId);

            await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
                assertThat(otlpRequests).anyMatch(body -> contains(body, HexFormat.of().parseHex(traceId))
                        && contains(body, HexFormat.of().parseHex(spanId))
                        && contains(body, "group-buy-market-user".getBytes(StandardCharsets.UTF_8)));
                assertThat(esDocuments).anyMatch(document ->
                        "event=user.queried userId=101".equals(document.path("message").asText())
                                && traceId.equals(document.path("traceId").asText())
                                && spanId.equals(document.path("spanId").asText()));
            });

            HttpClient client = HttpClient.newHttpClient();
            HttpResponse<String> metrics = client.send(HttpRequest.newBuilder()
                            .uri(URI.create("http://127.0.0.1:19464/metrics")).timeout(Duration.ofSeconds(5)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(metrics.statusCode()).isEqualTo(200);
            assertThat(metrics.body()).contains("jvm_memory_used_bytes", "target_info", "group-buy-market-user");
        } finally {
            reference.destroy();
            service.unexport();
            framework.destroy();
            logger.detachAppender(events);
            logger.setLevel(previousLevel);
            events.stop();
            ((ch.qos.logback.classic.LoggerContext) LoggerFactory.getILoggerFactory()).stop();
            logging.cleanUp();
            logging.beforeInitialize();
            logging.initialize(new LoggingInitializationContext(new StandardEnvironment()),
                    "classpath:logback-spring.xml", null);
            receiver.stop(0);
        }
    }

    private static boolean contains(byte[] haystack, byte[] needle) {
        outer: for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) continue outer;
            }
            return true;
        }
        return false;
    }
}
