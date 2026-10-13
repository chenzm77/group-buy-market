package com.github.chenzm77.goods.infrastructure.config;

import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager;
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

class GoodsSentinelConfigurationTest {
    private static final String VALID_RULES = "[{\"resource\":\"goods.queryUserCoupons\",\"grade\":1,\"count\":0.5,\"timeWindow\":5,\"minRequestAmount\":10,\"statIntervalMs\":10000}]";

    @AfterEach
    void clearRules() {
        DegradeRuleManager.loadRules(List.of());
    }

    @Test
    void deploymentFileMatchesDefaultCoordinateAndResource() throws Exception {
        var settings = new GoodsSentinelConfiguration.NacosRuleProperties();
        Path root = Path.of("").toAbsolutePath();
        while (root != null && !Files.isDirectory(root.resolve("deploy/nacos/configs"))) {
            root = root.getParent();
        }
        assertNotNull(root, "找不到 deploy 配置目录");
        var rules = GoodsSentinelConfiguration.parseRules(Files.readString(root.resolve(
                "deploy/nacos/configs/extensions/" + settings.getDegradeDataId())));
        assertEquals(1, rules.size());
        assertEquals("goods.queryUserCoupons", rules.getFirst().getResource());
        assertEquals(0.5, rules.getFirst().getCount());
    }

    @Test
    void emptyArrayExplicitlyDisablesRules() {
        assertTrue(GoodsSentinelConfiguration.parseRules("[]").isEmpty());
    }

    @Test
    void malformedMissingOrInvalidRulesAreRejected() {
        for (String json : List.of("", "null", "{}", "[null]", "[{}]", "not-json", "[] []",
                "[{\"resource\":\"invalid\",\"count\":-1}]")) {
            assertThrows(IllegalArgumentException.class, () -> GoodsSentinelConfiguration.parseRules(json), json);
        }
    }

    @Test
    void nacosLoadsUpdatesAndClosesWithoutARealServer() throws Exception {
        ConfigService client = mock(ConfigService.class);
        when(client.getConfig(anyString(), anyString(), anyLong())).thenReturn(VALID_RULES);
        var settings = new GoodsSentinelConfiguration.NacosRuleProperties();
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
            var source = new GoodsSentinelConfiguration().sentinelDegradeDataSource(settings);
            try {
                assertEquals(1, DegradeRuleManager.getRules().size());
                ArgumentCaptor<Listener> listener = ArgumentCaptor.forClass(Listener.class);
                verify(client).addListener(eq(settings.getDegradeDataId()), eq(settings.getGroup()), listener.capture());
                // 错误更新不能清空原有保护。
                assertThrows(IllegalArgumentException.class, () -> listener.getValue().receiveConfigInfo("invalid"));
                assertEquals(1, DegradeRuleManager.getRules().size());
                listener.getValue().receiveConfigInfo("[]");
                assertTrue(DegradeRuleManager.getRules().isEmpty());
                listener.getValue().receiveConfigInfo(VALID_RULES);
                assertEquals(1, DegradeRuleManager.getRules().size());
            } finally {
                source.close();
            }
            verify(client).shutDown();
            verify(client).removeListener(eq(settings.getDegradeDataId()), eq(settings.getGroup()), any(Listener.class));
        }
    }

    @Test
    void springBindsCoordinatesAndSupportsExplicitDisable() throws Exception {
        ConfigService client = mock(ConfigService.class);
        when(client.getConfig(eq("custom-degrade.json"), eq("CUSTOM_GROUP"), anyLong())).thenReturn(VALID_RULES);
        var runner = new ApplicationContextRunner().withUserConfiguration(GoodsSentinelConfiguration.class);
        try (var factory = mockStatic(NacosFactory.class)) {
            factory.when(() -> NacosFactory.createConfigService(any(Properties.class))).thenReturn(client);
            runner.withPropertyValues("sentinel.enabled=false").run(context -> {
                assertNull(context.getStartupFailure());
                assertFalse(context.containsBean("sentinelDegradeDataSource"));
            });
            verifyNoInteractions(client);
            runner.withPropertyValues("sentinel.nacos.group=CUSTOM_GROUP",
                    "sentinel.nacos.degrade-data-id=custom-degrade.json").run(context -> {
                assertNull(context.getStartupFailure());
                assertTrue(context.containsBean("sentinelDegradeDataSource"));
                assertEquals(1, DegradeRuleManager.getRules().size());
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
                    () -> new GoodsSentinelConfiguration().sentinelDegradeDataSource(new GoodsSentinelConfiguration.NacosRuleProperties()));
            assertTrue(failure.getMessage().contains("初始化 Nacos"));
            verify(client).shutDown();
        }
    }
}
