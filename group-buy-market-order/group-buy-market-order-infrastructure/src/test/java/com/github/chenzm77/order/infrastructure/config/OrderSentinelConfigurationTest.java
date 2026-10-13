package com.github.chenzm77.order.infrastructure.config;

import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.config.listener.Listener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrderSentinelConfigurationTest {
    private static final String VALID_RULES = "[{\"resource\":\"order.createOrder\",\"grade\":1,\"count\":10}]";

    @AfterEach
    void clearRules() {
        FlowRuleManager.loadRules(List.of());
    }

    @Test
    void deploymentFileMatchesDefaultCoordinateAndResource() throws Exception {
        var settings = new OrderSentinelConfiguration.NacosRuleProperties();
        Path root = Path.of("").toAbsolutePath();
        while (root != null && !Files.isDirectory(root.resolve("deploy/nacos/configs"))) {
            root = root.getParent();
        }
        assertNotNull(root, "找不到 deploy 配置目录");
        var rules = OrderSentinelConfiguration.parseRules(Files.readString(root.resolve(
                "deploy/nacos/configs/extensions/" + settings.getFlowDataId())));
        assertEquals(1, rules.size());
        assertEquals("order.createOrder", rules.getFirst().getResource());
        assertEquals(10, rules.getFirst().getCount());
    }

    @Test
    void emptyArrayExplicitlyDisablesRules() {
        assertTrue(OrderSentinelConfiguration.parseRules("[]").isEmpty());
    }

    @Test
    void malformedMissingOrInvalidRulesAreRejected() {
        for (String json : List.of("", "null", "{}", "[null]", "[{}]", "not-json", "[] []",
                "[{\"resource\":\"invalid\",\"count\":-1}]")) {
            assertThrows(IllegalArgumentException.class, () -> OrderSentinelConfiguration.parseRules(json), json);
        }
    }

    @Test
    void nacosLoadsUpdatesAndClosesWithoutARealServer() throws Exception {
        ConfigService client = mock(ConfigService.class);
        when(client.getConfig(anyString(), anyString(), anyLong())).thenReturn(VALID_RULES);
        var settings = new OrderSentinelConfiguration.NacosRuleProperties();
        settings.setUsername("test-user");
        settings.setPassword("test-password");
        try (var factory = mockStatic(NacosFactory.class)) {
            factory.when(() -> NacosFactory.createConfigService(any(Properties.class))).thenAnswer(invocation -> {
                Properties connection = invocation.getArgument(0);
                assertEquals("group-buy-market-dev", connection.getProperty(PropertyKeyConst.NAMESPACE));
                assertEquals("127.0.0.1:8848", connection.getProperty(PropertyKeyConst.SERVER_ADDR));
                assertEquals("test-user", connection.getProperty(PropertyKeyConst.USERNAME));
                return client;
            });
            var source = new OrderSentinelConfiguration().sentinelFlowDataSource(settings);
            try {
                assertEquals(1, FlowRuleManager.getRules().size());
                ArgumentCaptor<Listener> listener = ArgumentCaptor.forClass(Listener.class);
                verify(client).addListener(eq(settings.getFlowDataId()), eq(settings.getGroup()), listener.capture());
                // 错误更新不能清空原有保护。
                assertThrows(IllegalArgumentException.class, () -> listener.getValue().receiveConfigInfo("invalid"));
                assertEquals(1, FlowRuleManager.getRules().size());
                listener.getValue().receiveConfigInfo("[]");
                assertTrue(FlowRuleManager.getRules().isEmpty());
                listener.getValue().receiveConfigInfo(VALID_RULES);
                assertEquals(1, FlowRuleManager.getRules().size());
            } finally {
                source.close();
            }
            verify(client).shutDown();
            verify(client).removeListener(eq(settings.getFlowDataId()), eq(settings.getGroup()), any(Listener.class));
        }
    }

    @Test
    void springBindsCoordinatesAndSupportsExplicitDisable() throws Exception {
        ConfigService client = mock(ConfigService.class);
        when(client.getConfig(eq("custom-flow.json"), eq("CUSTOM_GROUP"), anyLong())).thenReturn(VALID_RULES);
        var runner = new ApplicationContextRunner().withUserConfiguration(OrderSentinelConfiguration.class);
        try (var factory = mockStatic(NacosFactory.class)) {
            factory.when(() -> NacosFactory.createConfigService(any(Properties.class))).thenReturn(client);
            runner.withPropertyValues("sentinel.enabled=false").run(context -> {
                assertNull(context.getStartupFailure());
                assertFalse(context.containsBean("sentinelFlowDataSource"));
            });
            verifyNoInteractions(client);
            runner.withPropertyValues("sentinel.nacos.group=CUSTOM_GROUP",
                    "sentinel.nacos.flow-data-id=custom-flow.json").run(context -> {
                assertNull(context.getStartupFailure());
                assertTrue(context.containsBean("sentinelFlowDataSource"));
                assertEquals(1, FlowRuleManager.getRules().size());
            });
            verify(client).shutDown();
        }
    }

    @Test
    void missingInitialConfigFailsStartupAndClosesClient() throws Exception {
        ConfigService client = mock(ConfigService.class);
        try (var factory = mockStatic(NacosFactory.class)) {
            factory.when(() -> NacosFactory.createConfigService(any(Properties.class))).thenReturn(client);
            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> new OrderSentinelConfiguration().sentinelFlowDataSource(new OrderSentinelConfiguration.NacosRuleProperties()));
            assertTrue(failure.getMessage().contains("初始化 Nacos"));
            verify(client).shutDown();
        }
    }
}
