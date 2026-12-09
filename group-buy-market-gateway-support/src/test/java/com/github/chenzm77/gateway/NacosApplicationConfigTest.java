package com.github.chenzm77.gateway;

import com.alibaba.cloud.nacos.NacosConfigManager;
import com.alibaba.cloud.nacos.NacosConfigProperties;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.exception.NacosException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.yaml.snakeyaml.Yaml;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 使用真实 ConfigData 加载器，只有 Nacos 网络客户端用测试替身。 */
class NacosApplicationConfigTest {
    private static final String GROUP = "CONFIG_TEST";

    @ParameterizedTest
    @ValueSource(strings = {"auth", "user", "goods", "inventory", "groupbuy", "marketing", "order",
            "payment", "fulfillment", "refund", "search", "media"})
    @SuppressWarnings("unchecked")
    void localConfigurationOnlyContainsBootstrapAndExplicitImports(String service) throws Exception {
        Map<String, Object> local = new Yaml().load(Files.readString(localConfig(service)));
        assertEquals(Set.of("spring"), local.keySet());
        Map<String, Object> spring = (Map<String, Object>) local.get("spring");
        assertEquals(Set.of("application", "nacos", "config"), spring.keySet());
        assertEquals(Map.of("name", name(service)), spring.get("application"));

        Map<String, Object> nacos = (Map<String, Object>) spring.get("nacos");
        Map<String, Object> connection = (Map<String, Object>) nacos.get("config");
        assertEquals("${NACOS_SERVER_ADDR:127.0.0.1:8848}", connection.get("server-addr"));
        assertEquals("${NACOS_NAMESPACE:group-buy-market-dev}", connection.get("namespace"));
        assertEquals("${NACOS_GROUP:GROUP_BUY_MARKET}", connection.get("group"));
        assertEquals("${NACOS_USERNAME:}", connection.get("username"));
        assertEquals("${NACOS_PASSWORD:}", connection.get("password"));

        Map<String, Object> config = (Map<String, Object>) spring.get("config");
        List<String> locations = (List<String>) config.get("import");
        assertEquals(expectedDataIds(service).stream().map(id -> "nacos:" + id).toList(), locations);
        for (String dataId : expectedDataIds(service)) {
            assertTrue(Files.isRegularFile(remoteConfig(dataId)), dataId);
        }

        String appPom = Files.readString(root().resolve(name(service) + "/" + name(service) + "-app/pom.xml"));
        assertTrue(appPom.contains("<artifactId>spring-alibaba-nacos-config</artifactId>"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"auth", "user", "goods", "inventory", "groupbuy", "marketing", "order",
            "payment", "fulfillment", "refund", "search", "media"})
    void nacosYamlIsLoadedBeforeApplicationBeansAreCreated(String service) throws Exception {
        ConfigService client = mock(ConfigService.class);
        when(client.getConfig(anyString(), eq(GROUP), anyLong())).thenAnswer(invocation ->
                Files.readString(remoteConfig(invocation.getArgument(0))));
        AtomicReference<NacosConfigProperties> connection = new AtomicReference<>();
        SpringApplication application = application(service, client, connection);

        try (ConfigurableApplicationContext context = application.run(arguments())) {
            Environment environment = context.getEnvironment();
            // 此 Bean 在容器初始化时读取必需的远程属性，证明不是 Ready 事件之后才拉配置。
            assertEquals(name(service), context.getBean("loadedServiceName", String.class));
            assertEquals("dubbo", environment.getProperty("dubbo.protocol.name"));
            assertEquals("nacos://registry-test:8848", environment.getProperty("dubbo.registry.address"));
            assertEquals("true", environment.getProperty("logging.register-shutdown-hook"));
            // 配置本身也引用 NACOS_NAMESPACE，因此应解析到当前启动环境。
            assertEquals("BOOTSTRAP_TEST_NS", environment.getProperty("gateway-api.nacos.namespace"));
            assertEquals(GROUP, environment.getProperty("gateway-api.nacos.group"));

            List<String> dataIds = expectedDataIds(service);
            if (dataIds.contains("group-buy-market-mysql.yaml")) {
                assertEquals("config-test-user", environment.getProperty("spring.datasource.username"));
                assertEquals("config-test-password", environment.getProperty("spring.datasource.password"));
                assertTrue(environment.getRequiredProperty("spring.datasource.url").startsWith("jdbc:mysql://"));
            }
            if (dataIds.contains("group-buy-market-redis.yaml")) {
                assertEquals("redis-test", environment.getProperty("spring.data.redis.host"));
            }
            if (service.equals("order")) {
                assertEquals("30", environment.getProperty("order.creation.lease-seconds"));
                assertEquals("group-buy-market-order-sentinel-flow.json",
                        environment.getProperty("sentinel.nacos.flow-data-id"));
            }
            if (service.equals("goods")) {
                assertEquals("group-buy-market-goods-sentinel-degrade.json",
                        environment.getProperty("sentinel.nacos.degrade-data-id"));
            }
            if (service.equals("auth")) {
                assertEquals("{\"code\":\"##code##\",\"min\":\"5\"}",
                        environment.getProperty("aliyun.pnvs.template-param"));
            }
            for (String dataId : dataIds) {
                verify(client).getConfig(dataId, GROUP, 3000L);
            }
        }
        assertNotNull(connection.get());
        assertEquals("BOOTSTRAP_TEST_NS", connection.get().getNamespace());
        assertEquals(GROUP, connection.get().getGroup());
        assertEquals("config-user", connection.get().getUsername());
        assertEquals("config-password", connection.get().getPassword());
    }

    @Test
    void remoteReadFailureDoesNotFallBackToLocalFullConfiguration() throws Exception {
        ConfigService client = mock(ConfigService.class);
        when(client.getConfig(anyString(), anyString(), anyLong()))
                .thenThrow(new NacosException(500, "Nacos unavailable"));
        SpringApplication application = application("user", client, new AtomicReference<>());

        assertThrows(RuntimeException.class, () -> {
            try (ConfigurableApplicationContext ignored = application.run(arguments())) {
                fail("Nacos read failure must prevent startup");
            }
        });
    }

    private SpringApplication application(String service, ConfigService client,
                                          AtomicReference<NacosConfigProperties> connection) {
        NacosConfigManager manager = mock(NacosConfigManager.class);
        when(manager.getConfigService()).thenReturn(client);
        SpringApplication application = new SpringApplication(ConfigProbe.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setBannerMode(Banner.Mode.OFF);
        application.setLogStartupInfo(false);
        application.setRegisterShutdownHook(false);
        application.setDefaultProperties(Map.of("spring.config.location", localConfig(service).toUri().toString(),
                "logging.level.root", "OFF"));
        application.addBootstrapRegistryInitializer(registry -> {
            registry.register(NacosConfigManager.class, bootstrapContext -> manager);
            registry.addCloseListener(event -> connection.set(
                    event.getBootstrapContext().get(NacosConfigProperties.class)));
        });
        return application;
    }

    private String[] arguments() {
        return new String[]{
                "--NACOS_SERVER_ADDR=127.0.0.1:8848", "--NACOS_NAMESPACE=BOOTSTRAP_TEST_NS",
                "--NACOS_GROUP=" + GROUP, "--NACOS_USERNAME=config-user", "--NACOS_PASSWORD=config-password",
                "--NACOS_ADDRESS=nacos://registry-test:8848", "--MYSQL_USERNAME=config-test-user",
                "--MYSQL_PASSWORD=config-test-password", "--REDIS_HOST=redis-test"
        };
    }

    private List<String> expectedDataIds(String service) {
        List<String> shared = switch (service) {
            case "auth" -> List.of("dubbo", "redis");
            case "search" -> List.of("dubbo", "rocketmq");
            case "user" -> List.of("common", "dubbo", "mysql");
            case "goods", "inventory", "groupbuy", "marketing", "order" -> List.of("common", "dubbo", "mysql", "redis", "rocketmq");
            case "media" -> List.of("common", "dubbo", "mysql");
            default -> List.of("common", "dubbo", "mysql", "rocketmq");
        };
        List<String> result = new ArrayList<>();
        for (String item : shared) result.add("group-buy-market-" + item + ".yaml");
        result.add(name(service) + ".yaml");
        switch (service) {
            case "auth" -> result.add("group-buy-market-auth-aliyun.yaml");
            case "order" -> result.add("group-buy-market-order-creation.yaml");
            case "payment" -> result.add("group-buy-market-payment-alipay.yaml");
            case "search" -> result.add("group-buy-market-search-elasticsearch.yaml");
            case "media" -> result.add("group-buy-market-media-oss.yaml");
            default -> { }
        }
        return result;
    }

    private Path remoteConfig(String dataId) {
        for (String directory : List.of("shared", "services", "extensions")) {
            Path path = root().resolve("deploy/nacos/configs/" + directory + "/" + dataId);
            if (Files.isRegularFile(path)) return path;
        }
        throw new IllegalArgumentException("Unknown Nacos DataId: " + dataId);
    }

    private Path localConfig(String service) {
        return root().resolve(name(service) + "/" + name(service) + "-trigger/src/main/resources/application.yml");
    }

    private String name(String service) {
        return "group-buy-market-" + service;
    }

    private Path root() {
        Path current = Path.of(System.getProperty("basedir", ".")).toAbsolutePath();
        return Files.isDirectory(current.resolve("deploy/nacos")) ? current : current.getParent();
    }

    @Configuration(proxyBeanMethods = false)
    static class ConfigProbe {
        @Bean
        String loadedServiceName(Environment environment) {
            return environment.getRequiredProperty("dubbo.application.name");
        }
    }
}
