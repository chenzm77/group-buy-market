package com.github.chenzm77.gateway;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.config.ConfigService;
import com.github.chenzm77.common.gateway.GatewayApiCatalog;
import com.github.chenzm77.common.gateway.GatewayApiManifest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** 显式指定隔离的 Nacos 测试端点才运行；每次创建独立 Group，结束后清理自己的配置。 */
@EnabledIfSystemProperty(named = "gateway.test.nacos", matches = ".+")
class NacosGatewayApiPublisherIT {
    @Test
    void realServerSupportsCreateOnlyAndConcurrentCatalogRegistration() throws Exception {
        Properties properties = new Properties();
        properties.setProperty(PropertyKeyConst.SERVER_ADDR, System.getProperty("gateway.test.nacos"));
        String group = "GATEWAY_RELEASE_TEST_" + UUID.randomUUID().toString().replace("-", "");
        ConfigService client = NacosFactory.createConfigService(properties);
        List<String> cleanup = new ArrayList<>(List.of("create-only-probe", GatewayApiCatalog.DATA_ID));
        try {
            // 首次连接允许 SDK 完成 gRPC 握手，随后验证的是发布过程而非客户端启动速度。
            awaitRead(client, "not-existing", group, null);
            assertTrue(client.publishConfigCas("create-only-probe", group, "first",
                    NacosGatewayApiPublisher.CREATE_ONLY_MD5, "text"));
            assertFalse(client.publishConfigCas("create-only-probe", group, "second",
                    NacosGatewayApiPublisher.CREATE_ONLY_MD5, "text"));
            awaitRead(client, "create-only-probe", group, "first");

            int count = 12;
            var publisher = new NacosGatewayApiPublisher(client, group, 3000, 16, 200);
            List<GatewayApiManifest> manifests = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                var manifest = new GatewayApiManifest(3, "group-buy-market-user", "1.0." + i, List.of());
                manifests.add(manifest);
                cleanup.add(manifest.dataId());
            }
            try (var executor = Executors.newFixedThreadPool(count)) {
                List<Callable<NacosGatewayApiPublisher.PublicationResult>> calls = manifests.stream()
                        .<Callable<NacosGatewayApiPublisher.PublicationResult>>map(m -> () -> publisher.publish(m)).toList();
                for (var future : executor.invokeAll(calls)) assertNotNull(future.get(30, TimeUnit.SECONDS));
            }
            String expectedCatalog = NacosGatewayApiPublisher.encode(new GatewayApiCatalog(2,
                    manifests.stream().map(GatewayApiManifest::dataId).toList()));
            awaitRead(client, GatewayApiCatalog.DATA_ID, group, expectedCatalog);
            for (var manifest : manifests) {
                awaitRead(client, manifest.dataId(), group, NacosGatewayApiPublisher.encode(manifest));
                assertEquals(NacosGatewayApiPublisher.PublicationResult.ALREADY_CURRENT, publisher.publish(manifest));
            }
            // 同一个版本同时提交两份不同契约，必须只有一份被接受，且之后不能被改写。
            var first = new GatewayApiManifest(3, "group-buy-market-race", "1.0.0", List.of());
            var second = new GatewayApiManifest(3, "group-buy-market-race", "1.0.0", List.of(
                    new com.github.chenzm77.common.gateway.GatewayRoute("/api/race/read",
                            com.github.chenzm77.common.gateway.GatewayHttpMethod.GET,
                            com.github.chenzm77.common.gateway.GatewayAccess.PUBLIC,
                            "sample.RaceService", "", "1.0.0", "read", List.of())));
            cleanup.add(first.dataId());
            try (var executor = Executors.newFixedThreadPool(2)) {
                List<Callable<Boolean>> competitors = List.of(
                        () -> publishOrConflict(publisher, first), () -> publishOrConflict(publisher, second));
                int winners = 0;
                for (var future : executor.invokeAll(competitors)) if (future.get(30, TimeUnit.SECONDS)) winners++;
                assertEquals(1, winners);
            }
            var persisted = NacosGatewayApiPublisher.decode(client.getConfig(first.dataId(), group, 3000));
            var loser = persisted.equals(first) ? second : first;
            assertThrows(IllegalStateException.class, () -> publisher.publish(loser));
            assertEquals(persisted, NacosGatewayApiPublisher.decode(client.getConfig(first.dataId(), group, 3000)));

            // 服务端已存在数据时，不能用首次创建哨兵覆盖，包括非契约内容。
            assertFalse(client.publishConfigCas(manifests.getFirst().dataId(), group, "corrupt",
                    NacosGatewayApiPublisher.CREATE_ONLY_MD5, "json"));
        } finally {
            try {
                for (String dataId : cleanup) client.removeConfig(dataId, group);
            } finally {
                client.shutDown();
            }
        }
    }

    private boolean publishOrConflict(NacosGatewayApiPublisher publisher, GatewayApiManifest manifest) {
        try {
            publisher.publish(manifest);
            return true;
        } catch (IllegalStateException conflict) {
            assertTrue(conflict.getMessage().contains("同一服务版本的契约不一致"), conflict.getMessage());
            return false;
        }
    }

    private void awaitRead(ConfigService client, String id, String group, String expected) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        Exception lastFailure = null;
        String actual = null;
        do {
            try {
                actual = client.getConfig(id, group, 1000);
                if (java.util.Objects.equals(expected, actual)) return;
            } catch (Exception failure) {
                lastFailure = failure;
            }
            Thread.sleep(100);
        } while (System.nanoTime() < deadline);
        throw new AssertionError("Nacos 未返回预期配置：" + id + ", actual=" + actual, lastFailure);
    }
}
