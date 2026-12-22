package com.github.chenzm77.rpc.traffic;

import com.alibaba.cloud.nacos.NacosConfigManager;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.config.listener.Listener;
import org.apache.dubbo.config.ReferenceConfig;
import org.apache.dubbo.rpc.RpcContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RpcTrafficTest {
    private static final String SERVICE = "group-buy-market-groupbuy";
    private static final String EMPTY = "{\"schemaVersion\":1,\"services\":{}}";
    private static final String DATA_ID = "group-buy-market-gateway-traffic.json";
    private static final String GROUP = "GROUP_BUY_MARKET";

    static String rule(String service, String users, int percentage) {
        return """
                {"schemaVersion":1,"services":{"%s":{"defaultVersion":"1.0.0",
                "canary":{"version":"1.0.1","userIds":%s,"percentage":%d}}}}
                """.formatted(service, users, percentage);
    }

    @AfterEach
    void clearIdentity() {
        RpcContext.removeServerAttachment();
    }

    @ParameterizedTest
    @CsvSource({
            "group-buy-market-user,1,15", "group-buy-market-user,10001,20",
            "group-buy-market-order,10001,49", "group-buy-market-user,9007199254740993,53"
    })
    void matchesGatewayBucketThresholds(String service, long userId, int threshold) {
        TrafficPolicy below = TrafficPolicy.parse(rule(service, "[]", threshold - 1)).get(service);
        TrafficPolicy above = TrafficPolicy.parse(rule(service, "[]", threshold)).get(service);
        assertThat(below.select(service, userId)).isEqualTo("1.0.0");
        assertThat(above.select(service, userId)).isEqualTo("1.0.1");
    }

    @Test
    void httpEntryMigrationDoesNotChangeInternalRpcSelection() {
        String traffic = """
                {"schemaVersion":2,"services":{"user":{"defaultVersion":"1.0.0",
                "canary":{"version":"1.1.0","userIds":["42"],"percentage":0}}},
                "gatewayPolicies":[{"serviceName":"address","path":"/api/users/addresses","httpMethod":"GET","timeoutMs":250}],
                "routeOverrides":[{"httpMethod":"GET","path":"/api/users/addresses",
                "defaultTarget":{"serviceName":"address","serviceVersion":"2.0.0"}}]}
                """;
        var policies = TrafficPolicy.parse(traffic);
        assertThat(policies).containsOnlyKeys("user");
        assertThat(policies.get("user").select("user", 42)).isEqualTo("1.1.0");
        assertThat(policies.get("user").select("user", 0)).isEqualTo("1.0.0");
        for (String invalid : new String[]{traffic.replace("schemaVersion\":2", "schemaVersion\":1"),
                traffic.replace("schemaVersion\":2", "schemaVersion\":3"),
                "{\"schemaVersion\":2,\"services\":{},\"routeOverrides\":null}"}) {
            assertThatThrownBy(() -> TrafficPolicy.parse(invalid)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void rejectsMalformedOrAmbiguousRules() {
        String valid = rule(SERVICE, "[\"2\"]", 0);
        for (String invalid : new String[]{
                valid + "{}", valid.replace("\"percentage\":0", "\"percentage\":0,\"percentage\":1"),
                valid.replace("percentage", "Percentage"), valid.replace("\"1.0.1\"", "null"),
                valid.replace("\"1.0.1\"", "\"1.0.0\""), valid.replace(":0}", ":1.2}"),
                valid.replace("[\"2\"]", "[2]"), valid.replace("[\"2\"]", "[\"2\",\"2\"]"),
                valid.replace("[\"2\"]", "[\"01\"]"), valid.replace("[\"2\"]", "[\"9223372036854775808\"]"),
                valid.replace("[\"2\"]", "null"), valid.replace("group-buy-market-groupbuy", "A/B")}) {
            assertThatThrownBy(() -> TrafficPolicy.parse(invalid)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void bootLoadsOnceAndAtomicallyKeepsOrReplacesRules() throws Exception {
        ConfigService nacos = mock(ConfigService.class);
        NacosConfigManager manager = mock(NacosConfigManager.class);
        when(manager.getConfigService()).thenReturn(nacos);
        when(nacos.getConfigAndSignListener(eq(DATA_ID), eq(GROUP), anyLong(), any())).thenReturn(EMPTY);
        ArgumentCaptor<Listener> listener = ArgumentCaptor.forClass(Listener.class);
        new ApplicationContextRunner()
                .withPropertyValues("spring.application.name=group-buy-market-order")
                .withConfiguration(AutoConfigurations.of(RpcTrafficAutoConfiguration.class))
                .withBean(NacosConfigManager.class, () -> manager)
                .run(context -> {
                    RpcTrafficRouter router = context.getBean(RpcTrafficRouter.class);
                    verify(nacos).getConfigAndSignListener(eq(DATA_ID), eq(GROUP), anyLong(), listener.capture());
                    Listener changes = listener.getValue();
                    RpcContext.getServerAttachment().setAttachment("x-gbm-user-id", "9007199254740993");
                    assertThat(router.selectVersion(SERVICE, "1.0.0")).isEqualTo("1.0.0");
                    changes.receiveConfigInfo(rule(SERVICE, "[\"9007199254740993\"]", 0));
                    assertThat(router.selectVersion(SERVICE, "1.0.0")).isEqualTo("1.0.1");

                    String malformed = """
                            {"schemaVersion":1,"services":{"%s":{"defaultVersion":"1.0.0"},
                            "inventory":{"defaultVersion":"typo"}}}
                            """.formatted(SERVICE);
                    changes.receiveConfigInfo(malformed);
                    changes.receiveConfigInfo(null);
                    changes.receiveConfigInfo("invalid");
                    assertThat(router.selectVersion(SERVICE, "1.0.0")).isEqualTo("1.0.1");

                    RpcContext.removeServerAttachment();
                    changes.receiveConfigInfo(rule(SERVICE, "[]", 100));
                    assertThat(router.selectVersion(SERVICE, "1.0.0")).isEqualTo("1.0.0");
                    changes.receiveConfigInfo(EMPTY);
                    RpcContext.getServerAttachment().setAttachment("x-gbm-user-id", "9007199254740993");
                    assertThat(router.selectVersion(SERVICE, "1.0.0")).isEqualTo("1.0.0");

                    changes.receiveConfigInfo(rule("unrelated", "[]", 0));
                    assertThat(router.selectVersion(SERVICE, "1.0.0")).isEqualTo("1.0.0");
                    changes.receiveConfigInfo(rule(SERVICE, "[]", 0).replace("1.0.0", "1.2.0"));
                    assertThat(router.selectVersion(SERVICE, "1.0.0")).isEqualTo("1.2.0");
                });
        verify(nacos).removeListener(DATA_ID, GROUP, listener.getValue());
        verifyNoMoreInteractions(nacos);
    }

    @Test
    void invalidInitialPolicyFailsBeforeServingAndUnsubscribes() throws Exception {
        ConfigService nacos = mock(ConfigService.class);
        RpcTrafficRouter router = new RpcTrafficRouter();
        var subscription = new NacosRpcTrafficSubscription(nacos, router, "order", GROUP, DATA_ID);
        when(nacos.getConfigAndSignListener(DATA_ID, GROUP, 3000, subscription)).thenReturn(rule(SERVICE, "[]", 101));
        assertThatThrownBy(subscription::afterSingletonsInstantiated)
                .hasMessageContaining("order").hasRootCauseInstanceOf(IllegalArgumentException.class);
        verify(nacos).removeListener(DATA_ID, GROUP, subscription);
    }

    @Test
    void reactivationResetsTheGracePeriodAndRetiredReferencesCanReopen() {
        var router = new RpcTrafficRouter();
        var active = rule(SERVICE, "[]", 0);
        try (var configs = mockConstruction(ReferenceConfig.class);
             var references = new VersionedDubboReferences(router, null)) {
            var service = references.bind(SERVICE, "1.0.0", Runnable.class);
            service.get();
            var original = configs.constructed().getFirst();
            var switched = active.replace("1.0.0", "1.1.0");
            router.update(switched);
            references.retireUnused(0);
            router.update(active);
            references.retireUnused(TimeUnit.MINUTES.toNanos(4));
            router.update(switched);
            references.retireUnused(TimeUnit.MINUTES.toNanos(6));
            verify(original, never()).destroy();
            references.retireUnused(TimeUnit.MINUTES.toNanos(12));
            verify(original).destroy();
            router.update(active);
            service.get();
            assertThat(configs.constructed()).hasSize(2);
        }
    }

    @Test
    void onlyRetireVersionsOutsideTheDefaultCanaryAndFallback() {
        var router = new RpcTrafficRouter();
        router.update(rule(SERVICE, "[]", 0));
        assertThat(router.selects(SERVICE, "1.0.0", "0.1.0")).isTrue();
        assertThat(router.selects(SERVICE, "1.0.1", "0.1.0")).isTrue();
        assertThat(router.selects(SERVICE, "0.1.0", "0.1.0")).isFalse();
        router.update(EMPTY);
        assertThat(router.selects(SERVICE, "0.1.0", "0.1.0")).isTrue();
        assertThat(router.selects(SERVICE, "1.0.1", "0.1.0")).isFalse();
    }
}
